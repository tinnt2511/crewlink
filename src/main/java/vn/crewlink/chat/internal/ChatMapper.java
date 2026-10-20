package vn.crewlink.chat.internal;

import java.util.UUID;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import vn.crewlink.iam.UserDirectory;

@Mapper(componentModel = "spring")
interface ChatMapper {

	@Mapping(target = "content", expression = "java(message.isRecalled() ? null : message.getContent())")
	@Mapping(target = "attachment", expression = "java(attachment(message))")
	MessageView toView(ChatMessage message, UUID recipientId, String clientMsgId);

	/** Tài khoản chưa gắn nhân viên không có tên; không lấy số điện thoại thay vì sẽ lộ liên hệ cho người lạ. */
	@Mapping(target = "id", source = "userId")
	@Mapping(target = "fullName", source = "fullName", defaultValue = "Người dùng")
	ChatUserView toView(UserDirectory.Profile profile);

	@Mapping(target = "id", source = "userId")
	ChatContactView toView(UserDirectory.DirectoryEntry entry);

	/** Tin thu hồi không lộ cả tên/kích thước tệp. */
	default AttachmentView attachment(ChatMessage message) {
		if (message.isRecalled() || message.getFileId() == null) {
			return null;
		}
		return new AttachmentView(message.getFileName(), message.getFileContentType(), message.getFileSize());
	}
}
