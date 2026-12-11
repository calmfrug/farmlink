package com.farmlink.member.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(2)
public class DemoSeeder implements ApplicationRunner {

  @Override
  public void run(ApplicationArguments args) {}
}
