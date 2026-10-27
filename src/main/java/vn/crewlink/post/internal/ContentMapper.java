package vn.crewlink.post.internal;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import tools.jackson.databind.JsonNode;
import vn.crewlink.iam.UserDirectory;

@Mapper(componentModel = "spring")
interface ContentMapper {

	@Mapping(target = "id", source = "post.id")
	@Mapping(target = "pinned", expression = "java(post.getPinnedAt() != null)")
	@Mapping(target = "edited", expression = "java(post.getEditedAt() != null)")
	PostView toView(Post post, AuthorView author, List<TagView> tags, List<AuthorView> mentions, List<PostMediaView> media,
			ReactionSummary reactions);

	PostMediaView toView(PostMedia media);

	@Mapping(target = "id", source = "blog.id")
	@Mapping(target = "slug", source = "blog.slug")
	BlogSummaryView toSummary(Blog blog, AuthorView author, CategoryView category, List<TagView> tags, ReactionSummary reactions);

	@Mapping(target = "id", source = "blog.id")
	@Mapping(target = "slug", source = "blog.slug")
	@Mapping(target = "createdAt", source = "blog.createdAt")
	BlogView toView(Blog blog, AuthorView author, JsonNode body, List<BlogMediaView> media, CategoryView category,
			List<TagView> tags, ReactionSummary reactions, ReviewView lastReview);

	BlogMediaView toView(BlogMedia media);

	CategoryView toView(BlogCategory category);

	TagView toView(Tag tag);

	@Mapping(target = "id", source = "review.id")
	@Mapping(target = "createdAt", source = "review.createdAt")
	ReviewView toView(BlogReview review, AuthorView reviewer);

	@Mapping(target = "id", source = "revision.id")
	@Mapping(target = "createdBy", source = "creator")
	RevisionView toView(BlogRevision revision, AuthorView creator, JsonNode body);

	@Mapping(target = "id", source = "comment.id")
	CommentView toView(ContentComment comment, AuthorView author);

	@Mapping(target = "id", source = "reaction.id")
	@Mapping(target = "type", source = "reaction.reactionType")
	@Mapping(target = "reactedAt", source = "reaction.createdAt")
	ReactorView toView(ContentReaction reaction, AuthorView user);

	/** Tài khoản chưa gắn nhân viên không có tên; không lấy số điện thoại thay vì sẽ lộ liên hệ cho cả công ty. */
	@Mapping(target = "id", source = "userId")
	@Mapping(target = "fullName", source = "fullName", defaultValue = "Người dùng")
	AuthorView toView(UserDirectory.Profile profile);
}
