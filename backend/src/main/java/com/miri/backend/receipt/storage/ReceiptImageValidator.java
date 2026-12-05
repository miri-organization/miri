package com.miri.backend.receipt.storage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.springframework.web.multipart.MultipartFile;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

public final class ReceiptImageValidator {

	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
	private static final int PNG_HEADER = 0x49484452; // IHDR
	private static final int PNG_DATA = 0x49444154; // IDAT
	private static final int PNG_END = 0x49454e44; // IEND
	private static final int PNG_ANIMATION_CONTROL = 0x6163544c; // acTL
	private static final int PNG_FRAME_CONTROL = 0x6663544c; // fcTL
	private static final int PNG_FRAME_DATA = 0x66644154; // fdAT
	private static final int[][] ADAM7_PASSES = {
			{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4},
			{0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}
	};

	private final int maxBytes;
	private final int minWidth;
	private final int minHeight;
	private final int maxSide;
	private final long maxPixels;
	private final Semaphore processingPermits;

	public ReceiptImageValidator(int maxBytes, int minWidth, int minHeight, int maxSide, long maxPixels) {
		this(maxBytes, minWidth, minHeight, maxSide, maxPixels, new Semaphore(1));
	}

	public ReceiptImageValidator(int maxBytes, int minWidth, int minHeight, int maxSide, long maxPixels,
			Semaphore processingPermits) {
		this.maxBytes = maxBytes;
		this.minWidth = minWidth;
		this.minHeight = minHeight;
		this.maxSide = maxSide;
		this.maxPixels = maxPixels;
		this.processingPermits = processingPermits;
	}

	public ValidatedImage validate(MultipartFile image) {
		return validate(readUpload(image));
	}

	public ValidatedImage validate(byte[] source) {
		checkCompressedSize(source.length);
		if (!processingPermits.tryAcquire()) {
			throw new BusinessException(ErrorCode.RECEIPT_IMAGE_PROCESSING_BUSY);
		}
		try {
			Format format = detectFormat(source);
			if (format == Format.PNG) {
				checkPngStructure(source);
			} else if (source.length < 4 || source[source.length - 2] != (byte) 0xff
					|| source[source.length - 1] != (byte) 0xd9) {
				throw invalidImage();
			}

			BufferedImage decoded = decode(source, format);
			byte[] sanitized = encode(decoded, format);
			return new ValidatedImage(sanitized, format.contentType, decoded.getWidth(), decoded.getHeight());
		} finally {
			processingPermits.release();
		}
	}

	/** 바이트 상한은 지문을 계산하고 멱등 요청을 조회하기 전에 적용한다. */
	public byte[] readUpload(MultipartFile image) {
		checkCompressedSize(image.getSize());
		try (var input = image.getInputStream()) {
			byte[] source = input.readNBytes(maxBytes);
			if (input.read() != -1) {
				throw new BusinessException(ErrorCode.RECEIPT_IMAGE_TOO_LARGE);
			}
			if (source.length == 0) {
				throw invalidImage();
			}
			return source;
		} catch (IOException exception) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE, exception);
		}
	}

	private void checkCompressedSize(long size) {
		if (size > maxBytes) {
			throw new BusinessException(ErrorCode.RECEIPT_IMAGE_TOO_LARGE);
		}
	}

	private static Format detectFormat(byte[] source) {
		if (source.length >= PNG_SIGNATURE.length
				&& Arrays.equals(source, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length)) {
			return Format.PNG;
		}
		if (source.length >= 2 && source[0] == (byte) 0xff && source[1] == (byte) 0xd8) {
			return Format.JPEG;
		}
		throw new BusinessException(ErrorCode.UNSUPPORTED_RECEIPT_IMAGE_TYPE);
	}

	private void checkPngStructure(byte[] source) {
		Inflater inflater = new Inflater();
		try {
			checkPngChunks(source, inflater);
		} catch (DataFormatException exception) {
			throw new BusinessException(ErrorCode.INVALID_RECEIPT_IMAGE, exception);
		} finally {
			inflater.end();
		}
	}

	// ImageIO는 청크 CRC와 이미 읽을 수 있는 픽셀 뒤의 zlib 종료·체크섬까지 보장하지 않는다.
	private void checkPngChunks(byte[] source, Inflater inflater) throws DataFormatException {
		ByteBuffer chunks = ByteBuffer.wrap(source).position(PNG_SIGNATURE.length);
		CRC32 checksum = new CRC32();
		byte[] inflated = new byte[8192];
		long remaining = 0;
		boolean hasHeader = false;
		boolean hasData = false;
		boolean dataEnded = false;

		while (chunks.remaining() >= 12) {
			int length = chunks.getInt();
			int typeOffset = chunks.position();
			int type = chunks.getInt();
			int dataOffset = chunks.position();
			if (length < 0 || length > chunks.remaining() - Integer.BYTES) {
				throw invalidImage();
			}
			if (!hasHeader && type != PNG_HEADER) {
				throw invalidImage();
			}
			if (type == PNG_ANIMATION_CONTROL || type == PNG_FRAME_CONTROL || type == PNG_FRAME_DATA) {
				throw invalidImage();
			}

			checksum.reset();
			checksum.update(source, typeOffset, Integer.BYTES + length);
			chunks.position(chunks.position() + length);
			if (checksum.getValue() != Integer.toUnsignedLong(chunks.getInt())) {
				throw invalidImage();
			}
			if (type == PNG_HEADER) {
				if (hasHeader || length != 13) {
					throw invalidImage();
				}
				remaining = pngScanlineBytes(chunks, dataOffset);
				hasHeader = true;
			}
			if (type == PNG_DATA) {
				if (dataEnded) {
					throw invalidImage();
				}
				if (!inflater.finished()) {
					inflater.setInput(source, dataOffset, length);
					remaining = consumePngData(inflater, inflated, remaining);
				}
				hasData = true;
			} else if (hasData) {
				dataEnded = true;
			}
			if (type == PNG_END) {
				if (hasData && length == 0 && !chunks.hasRemaining() && inflater.finished() && remaining == 0) {
					return;
				}
				throw invalidImage();
			}
		}
		throw invalidImage();
	}

	private static long consumePngData(Inflater inflater, byte[] buffer, long remaining) throws DataFormatException {
		// 픽셀 한도 내 scanline 길이보다 한 바이트라도 더 나오면 중지한다. 출력은 보관하지 않는다.
		while (!inflater.finished()) {
			int produced = inflater.inflate(buffer, 0, (int) Math.min(buffer.length, remaining + 1));
			if (produced > remaining || inflater.needsDictionary()) {
				throw invalidImage();
			}
			if (produced == 0 && !inflater.finished()) {
				if (inflater.needsInput()) {
					break;
				}
				throw invalidImage();
			}
			remaining -= produced;
		}
		return remaining;
	}

	private long pngScanlineBytes(ByteBuffer chunks, int offset) {
		int width = chunks.getInt(offset);
		int height = chunks.getInt(offset + 4);
		checkDimensions(width, height);
		int depth = Byte.toUnsignedInt(chunks.get(offset + 8));
		int colorType = Byte.toUnsignedInt(chunks.get(offset + 9));
		boolean fullDepth = depth == 8 || depth == 16;
		boolean indexedDepth = depth == 1 || depth == 2 || depth == 4 || depth == 8;
		int bitsPerPixel = switch (colorType) {
			case 0 -> indexedDepth || depth == 16 ? depth : 0;
			case 2 -> fullDepth ? 3 * depth : 0;
			case 3 -> indexedDepth ? depth : 0;
			case 4 -> fullDepth ? 2 * depth : 0;
			case 6 -> fullDepth ? 4 * depth : 0;
			default -> 0;
		};
		int interlace = Byte.toUnsignedInt(chunks.get(offset + 12));
		if (bitsPerPixel == 0 || chunks.get(offset + 10) != 0 || chunks.get(offset + 11) != 0 || interlace > 1) {
			throw invalidImage();
		}
		if (interlace == 0) {
			return scanlineBytes(width, height, bitsPerPixel);
		}
		long total = 0;
		for (int[] pass : ADAM7_PASSES) {
			int passWidth = Math.max(0, (width - pass[0] + pass[2] - 1) / pass[2]);
			int passHeight = Math.max(0, (height - pass[1] + pass[3] - 1) / pass[3]);
			total += scanlineBytes(passWidth, passHeight, bitsPerPixel);
		}
		return total;
	}

	private static long scanlineBytes(int width, int height, int bitsPerPixel) {
		return width == 0 ? 0 : (((long) width * bitsPerPixel + 7) / 8 + 1) * height;
	}

	private BufferedImage decode(byte[] source, Format format) {
		var readers = ImageIO.getImageReadersByFormatName(format.name());
		if (!readers.hasNext()) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE);
		}
		var reader = readers.next();
		try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
			var warned = new AtomicBoolean();
			reader.addIIOReadWarningListener((imageReader, warning) -> warned.set(true));
			reader.setInput(input, false, true);
			int width = reader.getWidth(0);
			int height = reader.getHeight(0);
			checkDimensions(width, height);
			if (format == Format.JPEG && reader.getNumImages(true) != 1) {
				throw invalidImage();
			}
			BufferedImage decoded = reader.read(0);
			if (decoded == null || warned.get()) {
				throw invalidImage();
			}
			return decoded;
		} catch (IOException | IllegalArgumentException | IndexOutOfBoundsException exception) {
			throw new BusinessException(ErrorCode.INVALID_RECEIPT_IMAGE, exception);
		} finally {
			reader.dispose();
		}
	}

	private byte[] encode(BufferedImage decoded, Format format) {
		var writers = ImageIO.getImageWritersByFormatName(format.name());
		if (!writers.hasNext()) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE);
		}
		var writer = writers.next();
		var bytes = new ByteArrayOutputStream();
		try (var output = new BoundedImageOutput(bytes, maxBytes)) {
			writer.setOutput(output);
			writer.write(null, new IIOImage(copyPixels(decoded, format), null, null), writer.getDefaultWriteParam());
		} catch (IOException exception) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE, exception);
		} finally {
			writer.dispose();
		}
		return bytes.toByteArray();
	}

	private static BufferedImage copyPixels(BufferedImage decoded, Format format) {
		int type = format == Format.PNG && decoded.getColorModel().hasAlpha()
				? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
		var copy = new BufferedImage(decoded.getWidth(), decoded.getHeight(), type);
		var graphics = copy.createGraphics();
		try {
			graphics.drawImage(decoded, 0, 0, null);
		} finally {
			graphics.dispose();
		}
		return copy;
	}

	private void checkDimensions(int width, int height) {
		if (width < minWidth || height < minHeight || width > maxSide || height > maxSide
				|| (long) width * height > maxPixels) {
			throw invalidImage();
		}
	}

	private static BusinessException invalidImage() {
		return new BusinessException(ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	public record ValidatedImage(byte[] bytes, String contentType, int width, int height) {
	}

	private enum Format {
		JPEG("image/jpeg"),
		PNG("image/png");

		private final String contentType;

		Format(String contentType) {
			this.contentType = contentType;
		}
	}

	/** Bound writes into the seekable ImageIO cache before it flushes to the byte array. */
	private static final class BoundedImageOutput extends MemoryCacheImageOutputStream {

		private final int limit;

		private BoundedImageOutput(OutputStream target, int limit) {
			super(target);
			this.limit = limit;
		}

		@Override
		public void write(int value) throws IOException {
			checkAvailable(1);
			super.write(value);
		}

		@Override
		public void write(byte[] bytes, int offset, int length) throws IOException {
			checkAvailable(length);
			super.write(bytes, offset, length);
		}

		@Override
		public void seek(long position) throws IOException {
			if (position > limit) {
				throw new BusinessException(ErrorCode.RECEIPT_IMAGE_TOO_LARGE);
			}
			super.seek(position);
		}

		private void checkAvailable(int length) throws IOException {
			if (getStreamPosition() > (long) limit - length) {
				throw new BusinessException(ErrorCode.RECEIPT_IMAGE_TOO_LARGE);
			}
		}
	}

}
