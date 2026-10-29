package vn.crewlink.storage.internal.provider;

/** Bản ghi tệp còn nhưng object nhị phân không có trong kho lưu trữ. */
public class StorageObjectNotFoundException extends RuntimeException {
	public StorageObjectNotFoundException(String objectKey) {
		super("Tệp không tồn tại trong kho lưu trữ: " + objectKey);
	}
}
