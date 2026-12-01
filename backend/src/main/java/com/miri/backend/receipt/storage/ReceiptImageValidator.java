package com.miri.backend.receipt.storage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;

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

	private final int maxBytes;
	private final int minWidth;
	private final int minHeight;
	private final int maxSide;
	private final long maxPixels;

	public ReceiptImageValidator(int maxBytes, int minWidth, int minHeight, int maxSide, long maxPixels) {
		this.maxBytes = maxBytes;
		this.minWidth = minWidth;
		this.minHeight = minHeight;
		this.maxSide = maxSide;
		this.maxPixels = maxPixels;
	}

	public ValidatedImage validate(MultipartFile image) {
		byte[] source = readUpload(image);
		Format format = detectFormat(source);
		if (format == Format.PNG) {
			checkPngStructure(source);
		} else if (source.length < 4 || source[source.length - 2] != (byte) 0xff
				|| source[source.length - 1] != (byte) 0xd9) {
			throw invalidImage();
		}

		BufferedImage decoded = decode(source, format);
		byte[] sanitized = encode(decoded, format);
		return new ValidatedImage(sanitized, format.contentType, decoded.getWidth(), decoded.getHeight(), sha256(source));
	}

	private byte[] readUpload(MultipartFile image) {
		if (image.getSize() > maxBytes) {
			throw new BusinessException(ErrorCode.RECEIPT_IMAGE_TOO_LARGE);
		}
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

	// ImageIO can read APNG's default frame and ignore PNG chunk checksums.
	private static void checkPngStructure(byte[] source) {
		ByteBuffer chunks = ByteBuffer.wrap(source).position(PNG_SIGNATURE.length);
		CRC32 checksum = new CRC32();
		boolean hasHeader = false;
		boolean hasData = false;

		while (chunks.remaining() >= 12) {
			int length = chunks.getInt();
			int typeOffset = chunks.position();
			int type = chunks.getInt();
			if (length < 0 || length > chunks.remaining() - Integer.BYTES) {
				throw invalidImage();
			}
			if (!hasHeader && type != PNG_HEADER) {
				throw invalidImage();
			}
			if (type == PNG_HEADER) {
				if (hasHeader || length != 13) {
					throw invalidImage();
				}
				hasHeader = true;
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
			if (type == PNG_DATA) {
				hasData = true;
			}
			if (type == PNG_END) {
				if (hasData && length == 0 && !chunks.hasRemaining()) {
					return;
				}
				throw invalidImage();
			}
		}
		throw invalidImage();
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
			if (width < minWidth || height < minHeight || width > maxSide || height > maxSide
					|| (long) width * height > maxPixels) {
				throw invalidImage();
			}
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

	private static byte[] sha256(byte[] source) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(source);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}

	private static BusinessException invalidImage() {
		return new BusinessException(ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	public record ValidatedImage(byte[] bytes, String contentType, int width, int height, byte[] sourceHash) {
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
