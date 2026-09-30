package vn.crewlink.storage.internal.provider;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Nhà cung cấp lưu trữ mặc định trên Local Disk (Thư mục ./uploads/...).
 */
@Component
@ConditionalOnProperty(name = "crewlink.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalStorageProvider implements StorageProvider {

	private static final Logger log = LoggerFactory.getLogger(LocalStorageProvider.class);

	private final Path rootPath;

	public LocalStorageProvider(@Value("${crewlink.storage.local.base-path:./uploads}") String basePath) {
		this.rootPath = Paths.get(basePath).toAbsolutePath().normalize();
		try {
			Files.createDirectories(this.rootPath);
			log.info("Initialized LocalStorageProvider at base path: {}", this.rootPath);
		}
		catch (IOException e) {
			throw new IllegalStateException("Could not initialize local storage root directory: " + this.rootPath, e);
		}
	}

	@Override
	public String getStorageType() {
		return "LOCAL";
	}

	@Override
	public void write(String objectKey, InputStream inputStream, long sizeBytes, String contentType) {
		Path targetPath = resolvePath(objectKey);
		try {
			Files.createDirectories(targetPath.getParent());
			try (OutputStream out = Files.newOutputStream(targetPath, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
				inputStream.transferTo(out);
			}
			log.debug("Stored local file: {}", targetPath);
		}
		catch (IOException e) {
			throw new RuntimeException("Failed to write file to local storage: " + objectKey, e);
		}
	}

	@Override
	public Resource read(String objectKey) {
		Path targetPath = resolvePath(objectKey);
		if (!Files.exists(targetPath) || !Files.isReadable(targetPath)) {
			throw new RuntimeException("File not found or not readable: " + objectKey);
		}
		return new FileSystemResource(targetPath);
	}

	@Override
	public void delete(String objectKey) {
		Path targetPath = resolvePath(objectKey);
		try {
			Files.deleteIfExists(targetPath);
			log.debug("Deleted local file: {}", targetPath);
		}
		catch (IOException e) {
			log.warn("Failed to delete local file: {}", targetPath, e);
		}
	}

	@Override
	public boolean exists(String objectKey) {
		Path targetPath = resolvePath(objectKey);
		return Files.exists(targetPath);
	}

	private Path resolvePath(String objectKey) {
		// Ngăn chặn Path Traversal vulnerability (chặn '../')
		Path resolved = rootPath.resolve(objectKey).normalize();
		if (!resolved.startsWith(rootPath)) {
			throw new SecurityException("Invalid object key path traversal attempt: " + objectKey);
		}
		return resolved;
	}
}
