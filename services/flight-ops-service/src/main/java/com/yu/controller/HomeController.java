package com.yu.controller;

import com.yu.payload.response.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HomeController {
    @GetMapping
    public ApiResponse HomeController(){
        ApiResponse apiResponse = new ApiResponse("hey everyone i am flight_service of airline system");
        return apiResponse;
    }
}
