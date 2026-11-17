package com.yu.service;


import com.yu.payload.dto.UserDTO;
import com.yu.payload.response.AuthResponse;

public interface AuthService {

    AuthResponse login(String email, String password) throws Exception;
    AuthResponse signup(UserDTO req) throws Exception;

}
