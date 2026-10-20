package vn.crewlink.chat.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ChatConversationRepository extends JpaRepository<ChatConversation, UUID> {

	Optional<ChatConversation> findByUserAIdAndUserBId(UUID userAId, UUID userBId);

	/** Hai request tạo cùng cặp chạy song song thì chỉ một dòng được tạo, request kia DO NOTHING và không lỗi. */
	@Modifying
	@Query(value = """
			INSERT INTO chat_conversations (id, user_a_id, user_b_id)
			VALUES (:id, :userA, :userB)
			ON CONFLICT (user_a_id, user_b_id) DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(@Param("id") UUID id, @Param("userA") UUID userA, @Param("userB") UUID userB);
}
