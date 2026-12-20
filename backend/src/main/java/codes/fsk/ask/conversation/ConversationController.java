package codes.fsk.ask.conversation;

import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import codes.fsk.ask.conversation.ConversationDtos.Page;
import codes.fsk.ask.conversation.ConversationDtos.ReplyRequest;
import codes.fsk.ask.conversation.ConversationDtos.SubmissionResult;
import codes.fsk.ask.conversation.ConversationDtos.SubmitRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ConversationController {

    private final ConversationService service;
    private final CurrentUser currentUser;

    public ConversationController(ConversationService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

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
                                   HttpServletRequest httpRequest, HttpServletResponse response) {
        return service.submit(username, request, httpRequest, response);
    }

    @GetMapping("/api/public/conversations/{id}")
    public ConversationView get(@PathVariable UUID id, HttpServletRequest request) {
        return service.get(id, request);
    }

    @PostMapping("/api/conversations/{id}/replies")
    public ConversationView reply(@PathVariable UUID id, @RequestBody ReplyRequest request,
                                  HttpServletRequest httpRequest, HttpServletResponse response) {
        return service.reply(id, request, httpRequest, response);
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

    @GetMapping("/api/owner/conversations")
    public Page<ConversationView> ownerFeed(@RequestParam(defaultValue = "ALL") String status,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "10") int limit) {
        return service.ownerFeed(currentUser.requireUserId(), status, cursor, limit);
    }

    @PostMapping("/api/owner/conversations/{id}/approve")
    public ConversationView approve(@PathVariable UUID id) {
        return service.approve(currentUser.requireUserId(), id);
    }

    @PostMapping("/api/owner/messages/{id}/approve")
    public ConversationView approveMessage(@PathVariable UUID id) {
        return service.approveMessage(currentUser.requireUserId(), id);
    }

    @PostMapping("/api/owner/messages/{id}/reject")
    public ConversationView rejectMessage(@PathVariable UUID id) {
        return service.rejectMessage(currentUser.requireUserId(), id);
    }

    @PostMapping("/api/owner/conversations/{id}/hide")
    public ConversationView hide(@PathVariable UUID id) {
        return service.hide(currentUser.requireUserId(), id);
    }

    @PostMapping("/api/owner/conversations/{id}/unhide")
    public ConversationView unhide(@PathVariable UUID id) {
        return service.unhide(currentUser.requireUserId(), id);
    }

    @DeleteMapping("/api/owner/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(currentUser.requireUserId(), id);
    }

    @PostMapping("/api/owner/conversations/{id}/pin")
    public ConversationView pin(@PathVariable UUID id) {
        return service.pin(currentUser.requireUserId(), id, true);
    }

    @DeleteMapping("/api/owner/conversations/{id}/pin")
    public ConversationView unpin(@PathVariable UUID id) {
        return service.pin(currentUser.requireUserId(), id, false);
    }

    @PostMapping("/api/owner/conversations/{id}/block-sender")
    public ConversationView block(@PathVariable UUID id) {
        return service.blockSender(currentUser.requireUserId(), id);
    }

    @DeleteMapping("/api/owner/conversations/{id}/block-sender")
    public ConversationView unblock(@PathVariable UUID id) {
        return service.unblockSender(currentUser.requireUserId(), id);
    }
}
