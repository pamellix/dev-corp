package ru.clinic.repairs.notify;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class ProbeController {

    @GetMapping("/livez")
    public Map<String, String> livez() {
        return Map.of("status", "live");
    }

    @GetMapping("/readyz")
    public Map<String, String> readyz() {
        return Map.of("status", "ready");
    }
}
