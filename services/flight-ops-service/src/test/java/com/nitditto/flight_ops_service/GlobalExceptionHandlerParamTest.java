package com.nitditto.flight_ops_service;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.exception.GlobalExceptionHandler;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerParamTest {

  @RestController
  static class Probe {
    @GetMapping("/probe/{id}")
    String probe(@PathVariable("id") final UUID id, @RequestParam("onDate") final String onDate) {
      return id + onDate;
    }
  }

  private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe())
      .setControllerAdvice(new GlobalExceptionHandler()).build();

  @Test
  void malformedIdIsBadRequest() throws Exception {
    this.mvc.perform(get("/probe/abc?onDate=x")).andExpect(status().isBadRequest());
  }

  @Test
  void missingParameterIsBadRequest() throws Exception {
    this.mvc.perform(get("/probe/" + UUID.randomUUID())).andExpect(status().isBadRequest());
  }
}
