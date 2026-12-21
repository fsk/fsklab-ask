package codes.fsk.ask.conversation;

import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import codes.fsk.ask.conversation.ConversationDtos.ModerationRequest;
import codes.fsk.ask.conversation.ConversationDtos.Page;
import codes.fsk.ask.conversation.ConversationDtos.ReplyRequest;
import codes.fsk.ask.conversation.ConversationDtos.SubmissionResult;
import codes.fsk.ask.conversation.ConversationDtos.SubmitRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService service;
    private final ConversationShareService shareService;
    private final CurrentUser currentUser;

    @GetMapping("/api/public/profiles/{username}/conversations")
    public Page<ConversationView> publicFeed(@PathVariable String username,
                                             @RequestParam(defaultValue = "ALL") String filter,
                                             @RequestParam(required = false) String cursor,
                                             @RequestParam(defaultValue = "10") int limit,
                                             HttpServletRequest request) {
        return service.publicFeed(username, filter, cursor, limit, request);
    }

    @PostMapping("/api/public/profiles/{username}/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public SubmissionResult submit(@PathVariable String username, @RequestBody SubmitRequest request,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   HttpServletRequest httpRequest, HttpServletResponse response) {
        return service.submit(username, request, idempotencyKey, httpRequest, response);
    }

    @GetMapping("/api/public/conversations/{id}")
    public ConversationView get(@PathVariable UUID id, HttpServletRequest request) {
        return service.get(id, request);
    }

    @PostMapping("/api/conversations/{id}/replies")
    public ConversationView reply(@PathVariable UUID id, @RequestBody ReplyRequest request,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                  HttpServletRequest httpRequest, HttpServletResponse response) {
        return service.reply(id, request, idempotencyKey, httpRequest, response);
    }

    @PostMapping("/api/conversations/{id}/end")
    public ConversationView end(@PathVariable UUID id, HttpServletRequest request) {
        return service.end(id, request);
    }

    @GetMapping("/api/anonymous/conversations")
    public Page<ConversationView> inbox(@RequestParam(required = false) String cursor,
                                        @RequestParam(defaultValue = "10") int limit,
                                        HttpServletRequest request) {
        return service.anonymousInbox(cursor, limit, request);
    }

    @GetMapping("/api/owner/conversations/{id}/share-preview")
    public ResponseEntity<ConversationShareService.ConversationSharePreview> sharePreview(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        ConversationShareService.ConversationSharePreview preview = shareService.preview(userId, id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview);
    }

    @GetMapping("/api/owner/conversations")
    public Page<ConversationView> ownerFeed(@RequestParam(defaultValue = "ALL") String status,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "10") int limit) {
        UUID userId = currentUser.requireUserId();
        return service.ownerFeed(userId, status, cursor, limit);
    }

    @PostMapping("/api/owner/conversations/{id}/approve")
    public ConversationView approve(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.approve(userId, id);
    }

    @PostMapping("/api/owner/messages/{id}/approve")
    public ConversationView approveMessage(@PathVariable UUID id,
                                           @RequestBody(required = false) ModerationRequest request) {
        UUID userId = currentUser.requireUserId();
        return service.approveMessage(userId, id, request);
    }

    @PostMapping("/api/owner/messages/{id}/reject")
    public ConversationView rejectMessage(@PathVariable UUID id,
                                          @RequestBody(required = false) ModerationRequest request) {
        UUID userId = currentUser.requireUserId();
        return service.rejectMessage(userId, id, request);
    }

    @PostMapping("/api/owner/conversations/{id}/hide")
    public ConversationView hide(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.hide(userId, id);
    }

    @PostMapping("/api/owner/conversations/{id}/unhide")
    public ConversationView unhide(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.unhide(userId, id);
    }

    @DeleteMapping("/api/owner/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        service.delete(userId, id);
    }

    @PostMapping("/api/owner/conversations/{id}/pin")
    public ConversationView pin(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.pin(userId, id, true);
    }

    @DeleteMapping("/api/owner/conversations/{id}/pin")
    public ConversationView unpin(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.pin(userId, id, false);
    }

    @PostMapping("/api/owner/conversations/{id}/block-sender")
    public ConversationView block(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.blockSender(userId, id);
    }

    @DeleteMapping("/api/owner/conversations/{id}/block-sender")
    public ConversationView unblock(@PathVariable UUID id) {
        UUID userId = currentUser.requireUserId();
        return service.unblockSender(userId, id);
    }
}
