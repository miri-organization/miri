/**
 * 영수증 사진 자르기·인코딩(브라우저 canvas만 사용).
 *
 * - 사진의 EXIF 방향을 적용해 읽고, 자른 영역만 새 JPEG로 그린다. 원본 파일과 메타데이터(위치·기기 정보)는 보내지 않는다.
 * - 결과는 서버 기본 한도(`RECEIPT_IMAGE_LIMITS`) 안으로 맞춘다. 서버가 다시 검증·인코딩하므로 여기 검사는 미리 알려 주는 용도다.
 */
import { RECEIPT_IMAGE_LIMITS } from '../api/receipt';

/** 고를 수 있는 원본 사진 크기 상한. 디코딩 메모리를 넘기지 않기 위한 화면 쪽 제한이다 */
export const SOURCE_MAX_BYTES = 30 * 1024 * 1024;
/** 자르기 화면의 작업 해상도(긴 변). 휴대폰 사진(약 4000px)은 그대로, 더 크면 줄인다 */
const WORK_MAX_SIDE = 4096;

export class ImageInputError extends Error {}

/** 자르기 영역(작업 이미지 대비 비율 0~1) */
export interface CropRect {
  x: number;
  y: number;
  w: number;
  h: number;
}

export const FULL_RECT: CropRect = { x: 0, y: 0, w: 1, h: 1 };

/**
 * 자르기 시작 영역. 사진 전체가 아니라 가운데 일부를 보여 주고, 담당자가 품목 부분에 맞게 직접 옮기고 줄이게 한다.
 * 이 영역을 그대로는 보낼 수 없다(조정 전에는 다음 단계가 막힌다).
 */
export const START_RECT: CropRect = { x: 0.1, y: 0.25, w: 0.8, h: 0.4 };

/** 사진 전체(가장자리 1% 이내)를 고른 영역인지. 결제·개인정보가 함께 담기므로 그대로 보내지 않는다 */
export function isWholeImage(rect: CropRect): boolean {
  return rect.x <= 0.01 && rect.y <= 0.01 && rect.x + rect.w >= 0.99 && rect.y + rect.h >= 0.99;
}

export interface WorkImage {
  canvas: HTMLCanvasElement;
  width: number;
  height: number;
}

/** 파일을 확인하고 방향을 적용해 작업 캔버스로 읽는다 */
export async function loadWorkImage(file: File): Promise<WorkImage> {
  if (!file.type.startsWith('image/')) throw new ImageInputError('사진 파일을 골라 주세요.');
  if (file.size > SOURCE_MAX_BYTES) throw new ImageInputError('사진이 너무 큽니다. 30MB 이하의 사진을 골라 주세요.');
  const source = await decode(file);
  try {
    const scale = Math.min(1, WORK_MAX_SIDE / Math.max(source.width, source.height));
    const width = Math.max(1, Math.round(source.width * scale));
    const height = Math.max(1, Math.round(source.height * scale));
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new ImageInputError('이 브라우저에서는 사진을 자를 수 없습니다.');
    ctx.fillStyle = '#fff';
    ctx.fillRect(0, 0, width, height);
    ctx.drawImage(source.image, 0, 0, width, height);
    return { canvas, width, height };
  } finally {
    source.close();
  }
}

interface Decoded {
  image: CanvasImageSource;
  width: number;
  height: number;
  close: () => void;
}

async function decode(file: File): Promise<Decoded> {
  if (typeof createImageBitmap === 'function') {
    try {
      const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
      return { image: bitmap, width: bitmap.width, height: bitmap.height, close: () => bitmap.close() };
    } catch {
      // 아래 <img> 경로로 다시 시도한다(일부 브라우저는 옵션을 지원하지 않는다)
    }
  }
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.decoding = 'async';
    img.src = url;
    await img.decode();
    // <img>는 기본적으로 EXIF 방향을 적용해 그린다(image-orientation: from-image)
    return { image: img, width: img.naturalWidth, height: img.naturalHeight, close: () => URL.revokeObjectURL(url) };
  } catch {
    URL.revokeObjectURL(url);
    throw new ImageInputError('이 사진은 열 수 없습니다. JPEG나 PNG 사진을 골라 주세요.');
  }
}

/** 작업 이미지를 90도 돌린다(시계 방향 1, 반시계 -1) */
export function rotateWork(work: WorkImage, direction: 1 | -1): WorkImage {
  const canvas = document.createElement('canvas');
  canvas.width = work.height;
  canvas.height = work.width;
  const ctx = canvas.getContext('2d');
  if (!ctx) return work;
  ctx.translate(canvas.width / 2, canvas.height / 2);
  ctx.rotate((direction * Math.PI) / 2);
  ctx.drawImage(work.canvas, -work.width / 2, -work.height / 2);
  return { canvas, width: canvas.width, height: canvas.height };
}

export function canvasBlob(canvas: HTMLCanvasElement, type: string, quality?: number): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new ImageInputError('사진을 만들지 못했습니다. 다시 시도해 주세요.'))), type, quality);
  });
}

export interface CroppedImage {
  blob: Blob;
  width: number;
  height: number;
}

/** 자른 영역을 한도 안의 JPEG로 만든다. 너무 작으면 오류, 크면 줄이고 용량이 넘치면 화질·크기를 낮춘다 */
export async function cropToJpeg(work: WorkImage, rect: CropRect): Promise<CroppedImage> {
  const limits = RECEIPT_IMAGE_LIMITS;
  if (isWholeImage(rect)) throw new ImageInputError('사진 전체는 보낼 수 없습니다. 품목 부분만 남게 영역을 줄여 주세요.');
  const sx = Math.round(rect.x * work.width);
  const sy = Math.round(rect.y * work.height);
  const sw = Math.max(1, Math.round(rect.w * work.width));
  const sh = Math.max(1, Math.round(rect.h * work.height));
  if (sw < limits.minWidth || sh < limits.minHeight) {
    throw new ImageInputError(`자른 영역이 너무 작습니다. 가로 ${limits.minWidth}px, 세로 ${limits.minHeight}px 이상으로 넓게 잘라 주세요.`);
  }
  let scale = Math.min(1, limits.maxSide / Math.max(sw, sh), Math.sqrt(limits.maxPixels / (sw * sh)));
  for (let attempt = 0; attempt < 6; attempt += 1) {
    const width = Math.max(1, Math.floor(sw * scale));
    const height = Math.max(1, Math.floor(sh * scale));
    if (width < limits.minWidth || height < limits.minHeight) break;
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) break;
    ctx.fillStyle = '#fff';
    ctx.fillRect(0, 0, width, height);
    ctx.drawImage(work.canvas, sx, sy, sw, sh, 0, 0, width, height);
    for (const quality of [0.9, 0.8, 0.7]) {
      const blob = await canvasBlob(canvas, 'image/jpeg', quality);
      if (blob.size <= limits.maxBytes) return { blob, width, height };
    }
    scale *= 0.8;
  }
  throw new ImageInputError('사진 용량을 줄이지 못했습니다. 품목 부분만 더 좁게 잘라 주세요.');
}

/** 한 변이 최소 비율보다 작아지지 않게 영역을 자른다 */
export function clampRect(rect: CropRect, min = 0.08): CropRect {
  const w = Math.min(1, Math.max(min, rect.w));
  const h = Math.min(1, Math.max(min, rect.h));
  const x = Math.min(1 - w, Math.max(0, rect.x));
  const y = Math.min(1 - h, Math.max(0, rect.y));
  return { x, y, w, h };
}

export function formatBytes(bytes: number) {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)}MB`;
  return `${Math.max(1, Math.round(bytes / 1024))}KB`;
}
