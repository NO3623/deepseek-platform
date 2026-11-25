package com.dsh.platform.auth;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EntryController {

    /**
     * Legacy bearer links are deliberately no longer accepted as a login method.
     */
    @GetMapping("/u/{token}")
    public ResponseEntity<Void> enter() {
        return ResponseEntity.status(302)
                .header(HttpHeaders.LOCATION, "/login?legacyLink=disabled")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }
}
