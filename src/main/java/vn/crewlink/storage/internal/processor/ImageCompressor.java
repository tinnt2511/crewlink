package vn.crewlink.storage.internal.processor;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Xử lý hình ảnh: Tạo ảnh thu nhỏ (Thumbnail 150x150) và tối ưu hóa kích thước ảnh.
 */
@Component
public class ImageCompressor {

	private static final Logger log = LoggerFactory.getLogger(ImageCompressor.class);

	public boolean isImage(String contentType) {
		return contentType != null && contentType.startsWith("image/") && !contentType.contains("svg");
	}

	/**
	 * Tạo ảnh thu nhỏ kích thước vuông (150x150) phục vụ hiển thị Avatar/Danh sách nhanh.
	 */
	public Optional<byte[]> createThumbnail(byte[] originalImageBytes, int targetWidth, int targetHeight) {
		try (InputStream in = new ByteArrayInputStream(originalImageBytes)) {
			BufferedImage originalImage = ImageIO.read(in);
			if (originalImage == null) {
				return Optional.empty();
			}

			int originalWidth = originalImage.getWidth();
			int originalHeight = originalImage.getHeight();

			// Tính toán crop khung hình trung tâm
			int cropSize = Math.min(originalWidth, originalHeight);
			int cropX = (originalWidth - cropSize) / 2;
			int cropY = (originalHeight - cropSize) / 2;

			BufferedImage croppedImage = originalImage.getSubimage(cropX, cropY, cropSize, cropSize);

			BufferedImage resizedImage = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = resizedImage.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.drawImage(croppedImage, 0, 0, targetWidth, targetHeight, null);
			g.dispose();

			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ImageIO.write(resizedImage, "jpg", out);
			return Optional.of(out.toByteArray());
		}
		catch (Exception e) {
			log.warn("Failed to generate image thumbnail", e);
			return Optional.empty();
		}
	}
}
