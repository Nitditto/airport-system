package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.DeadLetterReplayResponse;
import com.nitditto.payload.response.DeadLetterTopicResponse;
import com.nitditto.service.DeadLetterReplayService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/flight-instances/dlt")
@RequiredArgsConstructor
public class AdminDeadLetterController {

  private final DeadLetterReplayService deadLetterReplayService;

  @GetMapping
  public ResponseEntity<ApiResponse<List<DeadLetterTopicResponse>>> summary() {
    return ResponseEntity.ok(ApiResponse.success(this.deadLetterReplayService.summary()));
  }

  @PostMapping("/{topic}/replay")
  public ResponseEntity<ApiResponse<DeadLetterReplayResponse>> replay(@PathVariable("topic") final String topic,
      @RequestParam(defaultValue = "100") final int max, @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.deadLetterReplayService.replay(topic, max, actorId)));
  }
}
