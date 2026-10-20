package vn.crewlink.chat.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {

	/** Trang đầu: tin mới nhất, xếp từ mới đến cũ. */
	@Query(value = """
			SELECT * FROM chat_messages
			WHERE conversation_id = :conversationId
			ORDER BY created_at DESC, id DESC
			LIMIT :limit
			""", nativeQuery = true)
	List<ChatMessage> findLatest(@Param("conversationId") UUID conversationId, @Param("limit") int limit);

	/** So sánh theo cặp (created_at, id) để không bỏ sót tin có cùng thời điểm khi cuộn lên. */
	@Query(value = """
			SELECT * FROM chat_messages
			WHERE conversation_id = :conversationId
			  AND (created_at, id) < (SELECT c.created_at, c.id FROM chat_messages c WHERE c.id = :beforeId)
			ORDER BY created_at DESC, id DESC
			LIMIT :limit
			""", nativeQuery = true)
	List<ChatMessage> findBefore(@Param("conversationId") UUID conversationId,
			@Param("beforeId") UUID beforeId, @Param("limit") int limit);

	/** Bỏ qua tin đã thu hồi; pattern đã được escape ký tự đặc biệt của LIKE ở service. */
	@Query(value = """
			SELECT * FROM chat_messages
			WHERE conversation_id = :conversationId
			  AND recalled_at IS NULL
			  AND content ILIKE CONCAT('%', :pattern, '%')
			ORDER BY created_at DESC, id DESC
			LIMIT :limit
			""", nativeQuery = true)
	List<ChatMessage> search(@Param("conversationId") UUID conversationId,
			@Param("pattern") String escapedPattern, @Param("limit") int limit);
}
