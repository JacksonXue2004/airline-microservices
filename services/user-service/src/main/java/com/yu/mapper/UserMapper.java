package com.yu.mapper;

import com.yu.model.User;
import com.yu.payload.dto.UserDTO;

import java.util.List;
import java.util.stream.Collectors;

public class UserMapper {

    public static UserDTO toDTO(User user){
        if(user == null){return null;}
        return UserDTO.builder()
                .id(user.getId())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .lastLogin(user.getLastLogin())
                .role(user.getRole())
                .phone(user.getPhone())
                .build();
    }

    public static List<UserDTO> toDTOList(List<User> users){

        if (users == null) {
            return null;
        }

        return users.stream()
                .map(UserMapper::toDTO)
                .collect(Collectors.toList());
    }
}
