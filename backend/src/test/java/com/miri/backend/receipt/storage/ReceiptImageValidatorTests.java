package com.miri.backend.receipt.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import javax.imageio.ImageIO;
import javax.imageio.IIOImage;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

class ReceiptImageValidatorTests {

	private final ReceiptImageValidator validator = new ReceiptImageValidator(5 * 1024 * 1024, 128, 64, 6000, 12000000);

	@ParameterizedTest
	@CsvSource({"JPEG,image/jpeg", "PNG,image/png"})
	void usesActualFormatAndPreservesDimensions(String format, String contentType) throws Exception {
		byte[] original = image(format, 128, 64);

		var result = validator.validate(upload(original));

		assertThat(result.contentType()).isEqualTo(contentType);
		assertThat(result.width()).isEqualTo(128);
		assertThat(result.height()).isEqualTo(64);
		assertThat(ImageIO.read(new ByteArrayInputStream(result.bytes())).getWidth()).isEqualTo(128);
	}

	@Test
	void rejectsUnrecognizedFormatEvenWithJpegNameAndType() {
		assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", "receipt.jpg", "image/jpeg",
				"not a jpeg".getBytes(StandardCharsets.UTF_8))))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode())
						.isEqualTo(ErrorCode.UNSUPPORTED_RECEIPT_IMAGE_TYPE));
	}

	@ParameterizedTest
	@CsvSource({"JPEG,2", "PNG,8"})
	void rejectsTruncatedImages(String format, int missingBytes) throws IOException {
		byte[] original = image(format, 128, 64);

		assertRejected(Arrays.copyOf(original, original.length - missingBytes), ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	@Test
	void rejectsPngWithDamagedChunkChecksum() throws IOException {
		byte[] original = image("PNG", 128, 64);
		original[32] ^= 1; // IHDR checksum

		assertRejected(original, ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	@Test
	void acceptsConsecutiveIdatChunksWithSplitTrailerAndUnusedPadding() throws IOException {
		byte[] png = image("PNG", 128, 64);
		int length = ByteBuffer.wrap(png).getInt(33);
		int payload = 41;
		byte[] first = Arrays.copyOfRange(png, payload, payload + length - 2);
		byte[] last = Arrays.copyOfRange(png, payload + length - 2, payload + length + 2);
		last[2] = 0;
		last[3] = 0;
		var result = validator.validate(upload(withImageData(png, first, new byte[0], last)));
		assertThat(ImageIO.read(new ByteArrayInputStream(result.bytes())).getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
	}

	@Test
	void acceptsAdam7WithPackedScanlines() throws IOException {
		var indexed = new BufferedImage(131, 67, BufferedImage.TYPE_BYTE_BINARY);
		indexed.getRaster().setSample(130, 66, 0, 1);
		var bytes = new ByteArrayOutputStream();
		var writer = ImageIO.getImageWritersByFormatName("PNG").next();
		try (var output = new MemoryCacheImageOutputStream(bytes)) {
			writer.setOutput(output);
			var parameters = writer.getDefaultWriteParam();
			parameters.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
			writer.write(null, new IIOImage(indexed, null, null), parameters);
		} finally {
			writer.dispose();
		}
		byte[] png = bytes.toByteArray();
		assertThat(png[24]).isEqualTo((byte) 1); // bit depth
		assertThat(png[28]).isEqualTo((byte) 1); // Adam7
		var result = validator.validate(upload(png));
		assertThat(result.width()).isEqualTo(131);
		assertThat(result.height()).isEqualTo(67);
		assertThat(ImageIO.read(new ByteArrayInputStream(result.bytes())).getRGB(130, 66))
				.isEqualTo(Color.WHITE.getRGB());
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 1})
	void rejectsWrongScanlineByteCountEvenWithACompleteZlibStream(int difference) throws IOException {
		byte[] png = image("PNG", 128, 64);
		assertThat(png[24]).isEqualTo((byte) 8);
		assertThat(png[25]).isEqualTo((byte) 2); // three color samples
		var bytes = new ByteArrayOutputStream();
		try (var deflate = new DeflaterOutputStream(bytes)) {
			deflate.write(new byte[(128 * 3 + 1) * 64 + difference]);
		}
		assertRejected(withImageData(png, bytes.toByteArray()), ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	@Test
	void rejectsMultipleImagesInOneJpegUpload() throws IOException {
		byte[] original = image("JPEG", 128, 64);
		byte[] twoImages = ByteBuffer.allocate(original.length * 2).put(original).put(original).array();

		assertRejected(twoImages, ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	@Test
	void rejectsApngEvenWhenTheDefaultFrameIsReadable() throws IOException {
		byte[] animated = insertPngChunk(image("PNG", 128, 64), "acTL", ByteBuffer.allocate(8).putInt(1)
				.putInt(0).array());

		assertRejected(animated, ErrorCode.INVALID_RECEIPT_IMAGE);
	}

	@Test
	void reencodesPixelsWithoutCopyingPngTextMetadata() throws IOException {
		byte[] marker = "Description\0private text".getBytes(StandardCharsets.ISO_8859_1);
		byte[] original = insertPngChunk(image("PNG", 128, 64), "tEXt", marker);

		var result = validator.validate(upload(original));

		assertThat(new String(result.bytes(), StandardCharsets.ISO_8859_1)).doesNotContain("private text");
		assertThat(ImageIO.read(new ByteArrayInputStream(result.bytes())).getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
	}

	@Test
	void rejectsDimensionsOutsideMinimumMaximumAndPixelLimits() throws IOException {
		assertRejected(image("PNG", 127, 64), ErrorCode.INVALID_RECEIPT_IMAGE);
		assertRejected(image("PNG", 6001, 64), ErrorCode.INVALID_RECEIPT_IMAGE);
		var areaLimit = new ReceiptImageValidator(5 * 1024 * 1024, 128, 64, 6000, 8191);
		byte[] original = image("PNG", 128, 64);

		assertThatThrownBy(() -> areaLimit.validate(upload(original)))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode())
						.isEqualTo(ErrorCode.INVALID_RECEIPT_IMAGE));
	}

	@Test
	void rejectsEmptyFilesAndFilesAboveTheByteLimit() throws IOException {
		assertRejected(new byte[0], ErrorCode.INVALID_RECEIPT_IMAGE);
		byte[] original = image("PNG", 128, 64);
		var sizeLimit = new ReceiptImageValidator(original.length - 1, 128, 64, 6000, 12000000);

		assertThatThrownBy(() -> sizeLimit.validate(upload(original)))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode())
						.isEqualTo(ErrorCode.RECEIPT_IMAGE_TOO_LARGE));
	}

	@Test
	void rejectsSourceThatExpandsAboveTheLimitWhenReencoded() throws IOException {
		var image = new BufferedImage(128, 64, BufferedImage.TYPE_BYTE_BINARY);
		var random = new Random(317);
		for (int row = 0; row < image.getHeight(); row++) {
			for (int column = 0; column < image.getWidth(); column++) {
				image.getRaster().setSample(column, row, 0, random.nextInt(2));
			}
		}
		var compressed = new ByteArrayOutputStream();
		assertThat(ImageIO.write(image, "PNG", compressed)).isTrue();
		byte[] original = compressed.toByteArray();
		assertThat(validator.validate(upload(original)).bytes().length).isGreaterThan(original.length);
		var sizeLimit = new ReceiptImageValidator(original.length, 128, 64, 6000, 12000000);

		assertThatThrownBy(() -> sizeLimit.validate(upload(original)))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode())
						.isEqualTo(ErrorCode.RECEIPT_IMAGE_TOO_LARGE));
	}

	private void assertRejected(byte[] bytes, ErrorCode code) {
		assertThatThrownBy(() -> validator.validate(upload(bytes)))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
	}

	private MockMultipartFile upload(byte[] bytes) {
		return new MockMultipartFile("image", "receipt.txt", "text/plain", bytes);
	}

	private static byte[] image(String format, int width, int height) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		try {
			graphics.setColor(Color.BLUE);
			graphics.fillRect(0, 0, width, height);
		} finally {
			graphics.dispose();
		}
		var bytes = new ByteArrayOutputStream();
		assertThat(ImageIO.write(image, format, bytes)).isTrue();
		return bytes.toByteArray();
	}

	private static byte[] insertPngChunk(byte[] original, String type, byte[] data) {
		byte[] name = type.getBytes(StandardCharsets.US_ASCII);
		CRC32 crc = new CRC32();
		crc.update(name);
		crc.update(data);
		int afterImageHeader = 33;
		return ByteBuffer.allocate(original.length + data.length + 12)
				.put(original, 0, afterImageHeader)
				.putInt(data.length).put(name).put(data).putInt((int) crc.getValue())
				.put(original, afterImageHeader, original.length - afterImageHeader)
				.array();
	}

	private static byte[] withImageData(byte[] png, byte[]... dataChunks) throws IOException {
		int idatOffset = 33;
		int length = ByteBuffer.wrap(png).getInt(idatOffset);
		assertThat(ByteBuffer.wrap(png).getInt(idatOffset + 4)).isEqualTo(0x49444154);
		int afterIdat = idatOffset + 12 + length;
		assertThat(ByteBuffer.wrap(png).getInt(afterIdat + 4)).isEqualTo(0x49454e44);
		var bytes = new ByteArrayOutputStream();
		bytes.write(png, 0, idatOffset);
		try (var output = new DataOutputStream(bytes)) {
			byte[] type = "IDAT".getBytes(StandardCharsets.US_ASCII);
			for (byte[] data : dataChunks) {
				var crc = new CRC32();
				crc.update(type);
				crc.update(data);
				output.writeInt(data.length);
				output.write(type);
				output.write(data);
				output.writeInt((int) crc.getValue());
			}
			output.write(png, afterIdat, png.length - afterIdat);
		}
		return bytes.toByteArray();
	}

}
