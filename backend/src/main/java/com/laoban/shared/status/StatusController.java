package com.laoban.shared.status;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StatusController {
    public record Status(String service, String status) {}

    @GetMapping("/api/v1/status")
    public Status status() {
        return new Status("lao-ban-learning", "UP");
    }
}
