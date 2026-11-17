package com.yu.controller;


import com.yu.payload.response.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HomeController {

    @GetMapping
    public ApiResponse homeController(){

        ApiResponse apiResponse = new ApiResponse("I'm airline_core_service");

        return apiResponse;
    }
}
