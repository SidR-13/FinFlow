package com.finflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the FinFlow backend: a payment API with idempotent payment creation, a
 * double-entry ledger, rule-based fraud scoring and signed webhooks. The README shows how the parts
 * fit together.
 */
@SpringBootApplication
@EnableScheduling
public class FinflowBackendApplication {

  public static void main(String[] args) {
    SpringApplication.run(FinflowBackendApplication.class, args);
  }
}
