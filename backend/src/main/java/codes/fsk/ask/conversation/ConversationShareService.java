package codes.fsk.ask.conversation;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ConversationShareService {

    public static final String UNAVAILABLE_MESSAGE = "Bu konuşma artık paylaşıma uygun değil.";

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ProfileService profileService;
    private final AppProperties properties;

    public record ConversationSharePreview(
            String username,
            String displayName,
            String avatarUrl,
            String profileUrl,
            String conversationUrl,
            String question,
            String answer,
            String contentVersion
    ) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConversationSharePreview preview(UUID userId, UUID conversationId) {
        Profile profile = profileService.requireByUser(userId);
        Conversation conversation = conversations.findById(conversationId)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        boolean differentProfile = !conversation.getProfileId().equals(profile.getId());
        if (differentProfile) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        if (!conversation.isPublished()) {
            throw unavailable();
        }

        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(conversationId);
        Message question = null;
        Message answer = null;
        for (Message message : conversationMessages) {
            if (!message.isApproved()) {
                continue;
            }
            if (question == null && message.isAnonymous() && message.getPosition() == 0) {
                question = message;
            }
            if (answer == null && Message.OWNER.equals(message.getSenderType())) {
                answer = message;
            }
        }
        if (question == null || answer == null) {
            throw unavailable();
        }

        String profileUrl = profileService.profileUrl(profile);
        String conversationUrl = properties.baseUrl() + "/" + profile.getUsername() + "/c/" + conversation.getId();
        String versionSource = String.join("\n",
                conversation.getStatus(),
                profile.getUsername(),
                question.getContent(),
                answer.getContent(),
                Long.toString(question.getModerationRevision()),
                Long.toString(answer.getModerationRevision()));
        String contentVersion = CryptoUtils.sha256(versionSource);

        return new ConversationSharePreview(
                profile.getUsername(),
                profile.getDisplayName(),
                profile.publicAvatarUrl(),
                profileUrl,
                conversationUrl,
                question.getContent(),
                answer.getContent(),
                contentVersion);
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.CONFLICT, "SHARE_UNAVAILABLE", UNAVAILABLE_MESSAGE);
    }
}
