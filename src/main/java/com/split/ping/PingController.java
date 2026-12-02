package com.split.ping;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PingController {

    @GetMapping("/api/v1/ping")
    PingResponse ping() {
        return new PingResponse("ok");
    }
}
