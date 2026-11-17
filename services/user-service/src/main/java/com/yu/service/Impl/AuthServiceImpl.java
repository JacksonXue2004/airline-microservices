package com.yu.service.Impl;

import com.yu.config.JwtProvider;
import com.yu.enums.UserRole;
import com.yu.mapper.UserMapper;
import com.yu.model.User;
import com.yu.payload.dto.UserDTO;
import com.yu.payload.response.AuthResponse;
import com.yu.repository.UserRepository;
import com.yu.service.AuthService;
import com.yu.service.CustomUserDetailsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final CustomUserDetailsService customUserDetailsService;
    /*
    1.check if email already exists
    2. Encode password using BCrypt
    3. save user in database
    4. generate jwt token
    5. return token and user information
    */

    @Override
    public AuthResponse signup(UserDTO req) throws Exception {
        User existingUser = userRepository.findByEmail(req.getEmail());

        if(existingUser != null){
            throw new Exception("email already registered");
        }
        if(req.getRole() == UserRole.ROLE_ADMIN){
            throw new Exception("you cannot sign up system admins");
        }
        User newUser = User.builder()
                .email(req.getEmail())
                .password(passwordEncoder.encode(req.getPassword()))
                .phone(req.getPhone())
                .role(req.getRole())
                .fullName(req.getFullName())
                .lastLogin(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .createdAt(LocalDateTime.now())
                .build();
        User saveUser = userRepository.save(newUser);
        Authentication authentication = new UsernamePasswordAuthenticationToken(saveUser.getEmail()
                , saveUser.getPassword()
        );
        String jwt = jwtProvider.generateToken(authentication, saveUser.getId());
        AuthResponse authResponse = new AuthResponse();
        authResponse.setJwt(jwt);
        authResponse.setUser(UserMapper.toDTO(saveUser));
        authResponse.setTitle("Welcome" + saveUser.getFullName());
        authResponse.setMessage("Registered Successfully");
        return authResponse;
    }

    /*
    1. load user by email (use CustomUserDetailService)
    2. compare password with BCrypt
    3. update lastLogin time
    4. generate JWT token
    5. return token and user information.
    */

    @Override
    public AuthResponse login(String email, String password) throws Exception {
        Authentication authentication = authenticate(email, password);

        User user = userRepository.findByEmail(email);
        user.setLastLogin(LocalDateTime.now());
        userRepository.save(user);

        String jwt = jwtProvider.generateToken(authentication, user.getId());
        AuthResponse authResponse = new AuthResponse();
        authResponse.setJwt(jwt);
        authResponse.setUser(UserMapper.toDTO(user));
        authResponse.setTitle("Welcome" + user.getFullName());
        authResponse.setMessage("Registered Successfully");
        return authResponse;
    }

    private Authentication authenticate(String email, String password) throws Exception {
        UserDetails userDetails = customUserDetailsService.loadUserByUsername(email);

        if (!passwordEncoder.matches(
                password, userDetails.getPassword()
        )){
            throw new Exception("invalid password");
        }

        return new UsernamePasswordAuthenticationToken(userDetails,
                null,
                userDetails.getAuthorities());
    }


}
