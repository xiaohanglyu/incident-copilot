package dev.xiaohanglyu.incidentcopilot.common.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints that exist only to exercise the error handling and request identifier
 * behaviour the foundation provides. It lives in the test sources, so it is never
 * packaged with the application.
 */
@RestController
@RequestMapping("/test-support")
public class TestSupportController {

    @GetMapping("/echo")
    String echo() {
        return "ok";
    }

    @PostMapping("/incidents")
    String createIncident(@Valid @RequestBody IncidentRequest request) {
        return request.title();
    }

    @GetMapping("/incidents")
    String listIncidents(@RequestParam @Min(1) int pageSize) {
        return String.valueOf(pageSize);
    }

    @GetMapping("/failure")
    String fail() {
        // The message names something sensitive on purpose: no part of it may reach a client.
        throw new IllegalStateException("datasource password is hunter2");
    }

    record IncidentRequest(@NotBlank String title, @Min(1) int severity) {
    }
}
