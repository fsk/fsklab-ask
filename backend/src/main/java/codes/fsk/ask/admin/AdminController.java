package codes.fsk.ask.admin;

import codes.fsk.ask.admin.AdminDtos.ReportView;
import codes.fsk.ask.admin.AdminDtos.ResolveRequest;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/api/admin/metrics")
    public Map<String, Object> metrics() {
        return adminService.metrics();
    }

    @GetMapping("/api/admin/reports")
    public List<ReportView> listReports(@RequestParam(defaultValue = "OPEN") String status) {
        return adminService.listReports(status);
    }

    @GetMapping("/api/admin/conversations/{id}")
    public ConversationView conversation(@PathVariable UUID id) {
        return adminService.conversation(id);
    }

    @PostMapping("/api/admin/conversations/{id}/hide")
    public ConversationView hide(@PathVariable UUID id) {
        return adminService.hide(id);
    }

    @PostMapping("/api/admin/reports/{id}/resolve")
    public ReportView resolve(@PathVariable UUID id, @RequestBody ResolveRequest request) {
        return adminService.resolve(id, request);
    }
}
