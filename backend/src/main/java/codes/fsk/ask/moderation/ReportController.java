package codes.fsk.ask.moderation;

import codes.fsk.ask.moderation.ReportService.ReportRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @PostMapping("/api/public/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> report(@RequestBody ReportRequest request, HttpServletRequest httpRequest) {
        return reportService.report(request, httpRequest);
    }
}
