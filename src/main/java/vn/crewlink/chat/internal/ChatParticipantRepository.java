package vn.crewlink.chat.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ChatParticipantRepository extends JpaRepository<ChatParticipant, ChatParticipantId> {

	List<ChatParticipant> findByIdUserId(UUID userId);

	@Modifying
	@Query(value = """
			INSERT INTO chat_participants (conversation_id, user_id)
			VALUES (:conversationId, :userId)
			ON CONFLICT (conversation_id, user_id) DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(@Param("conversationId") UUID conversationId, @Param("userId") UUID userId);

	/**
	 * Số tin chưa đọc theo từng hội thoại: tin người kia gửi, mới hơn tin user đã đọc tới
	 * (chưa đọc tin nào thì đếm hết). Mỗi phần tử: [0] = conversation_id, [1] = số lượng.
	 */
	@Query(value = """
			SELECT m.conversation_id, COUNT(*)
			FROM chat_messages m
			JOIN chat_participants p
			  ON p.conversation_id = m.conversation_id AND p.user_id = :userId
			LEFT JOIN chat_messages lr
			  ON lr.id = p.last_read_message_id
			WHERE m.sender_id <> :userId
			  AND (lr.id IS NULL OR (m.created_at, m.id) > (lr.created_at, lr.id))
			GROUP BY m.conversation_id
			""", nativeQuery = true)
	List<Object[]> countUnreadByConversation(@Param("userId") UUID userId);
}
