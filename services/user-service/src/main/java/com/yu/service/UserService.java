package com.yu.service;

import com.yu.model.User;
import com.yu.payload.dto.UserDTO;

import java.util.List;

public interface UserService {

    UserDTO getUserByEmail(String email) throws Exception;

    UserDTO getUserById(Long id) throws Exception;
    List<UserDTO> getAllUsers();
}
