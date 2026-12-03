package com.smartcampus.visitor.client;

import com.smartcampus.visitor.dto.SecurityAlertRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "SECURITY-ALERT-SERVICE")
public interface SecurityAlertClient {

    @PostMapping("/security/alerts")
    void createAlert(@RequestBody SecurityAlertRequest alertRequest);
}
