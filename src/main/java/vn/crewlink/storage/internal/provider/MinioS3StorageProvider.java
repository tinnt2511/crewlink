package vn.crewlink.storage.internal.provider;

import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;

/**
 * Nhà cung cấp lưu trữ tùy chọn trên S3 / MinIO / SeaweedFS S3 API (chỉ kích hoạt khi crewlink.storage.type=s3).
 */
@Component
@ConditionalOnProperty(name = "crewlink.storage.type", havingValue = "s3")
public class MinioS3StorageProvider implements StorageProvider {

	private static final Logger log = LoggerFactory.getLogger(MinioS3StorageProvider.class);

	private final MinioClient minioClient;
	private final String bucket;

	public MinioS3StorageProvider(
			@Value("${crewlink.storage.s3.endpoint:http://localhost:9000}") String endpoint,
			@Value("${crewlink.storage.s3.access-key:crewlink}") String accessKey,
			@Value("${crewlink.storage.s3.secret-key:crewlink123}") String secretKey,
			@Value("${crewlink.storage.s3.bucket:crewlink}") String bucket
	) {
		this.bucket = bucket;
		this.minioClient = MinioClient.builder()
				.endpoint(endpoint)
				.credentials(accessKey, secretKey)
				.build();

		try {
			boolean found = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
			if (!found) {
				minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
				log.info("Created S3/MinIO bucket: {}", bucket);
			}
			log.info("Initialized MinioS3StorageProvider connected to bucket [{}] at endpoint [{}]", bucket, endpoint);
		}
		catch (Exception e) {
			log.warn("Could not verify/create MinIO bucket: {}. Will retry on demand.", bucket, e);
		}
	}

	/** Tạo bucket nếu thiếu — gọi lại mỗi lần ghi phòng khi lúc khởi động storage chưa sẵn sàng. */
	private void ensureBucket() throws Exception {
		if (!minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build()))
			minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
	}

	@Override
	public String getStorageType() {
		return "S3";
	}

	@Override
	public void write(String objectKey, InputStream inputStream, long sizeBytes, String contentType) {
		try {
			ensureBucket();
			minioClient.putObject(
					PutObjectArgs.builder()
							.bucket(bucket)
							.object(objectKey)
							.stream(inputStream, sizeBytes, -1)
							.contentType(contentType)
							.build()
			);
			log.debug("Stored object in S3: {}/{}", bucket, objectKey);
		}
		catch (Exception e) {
			throw new RuntimeException("Failed to upload object to S3: " + objectKey, e);
		}
	}

	@Override
	public Resource read(String objectKey) {
		try {
			InputStream stream = minioClient.getObject(
					GetObjectArgs.builder()
							.bucket(bucket)
							.object(objectKey)
							.build()
			);
			return new InputStreamResource(stream);
		}
		catch (ErrorResponseException e) {
			String code = e.errorResponse() == null ? null : e.errorResponse().code();
			if ("NoSuchKey".equals(code) || "NoSuchBucket".equals(code) || "NoSuchObject".equals(code))
				throw new StorageObjectNotFoundException(objectKey);
			throw new StorageUnavailableException("S3 trả lỗi khi đọc object: " + objectKey + " (" + code + ")", e);
		}
		catch (Exception e) {
			throw new StorageUnavailableException("Không đọc được object từ S3: " + objectKey, e);
		}
	}

	@Override
	public void delete(String objectKey) {
		try {
			minioClient.removeObject(
					RemoveObjectArgs.builder()
							.bucket(bucket)
							.object(objectKey)
							.build()
			);
			log.debug("Deleted object from S3: {}/{}", bucket, objectKey);
		}
		catch (Exception e) {
			log.warn("Failed to delete object from S3: {}", objectKey, e);
		}
	}

	@Override
	public boolean exists(String objectKey) {
		try {
			minioClient.statObject(
					StatObjectArgs.builder()
							.bucket(bucket)
							.object(objectKey)
							.build()
			);
			return true;
		}
		catch (Exception e) {
			return false;
		}
	}
}
