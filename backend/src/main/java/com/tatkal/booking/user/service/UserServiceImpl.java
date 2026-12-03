package com.tatkal.booking.user.service;

import com.tatkal.booking.common.exception.BusinessException;
import com.tatkal.booking.common.utils.JwtUtil;
import com.tatkal.booking.common.utils.SecurityUtils;
import com.tatkal.booking.user.dto.AuthResponseDto;
import com.tatkal.booking.user.dto.LoginRequestDto;
import com.tatkal.booking.user.dto.RegisterRequestDto;
import com.tatkal.booking.user.dto.UserResponseDto;
import com.tatkal.booking.user.entity.User;
import com.tatkal.booking.user.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public UserServiceImpl(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    @Override
    @Transactional
    public AuthResponseDto register(RegisterRequestDto request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new BusinessException("Email is already registered: " + request.email());
        }
        User user = new User(
                request.name().trim(),
                request.email().trim().toLowerCase(),
                request.phone(),
                passwordEncoder.encode(request.password()));
        userRepository.save(user);

        String token = jwtUtil.generateToken(user.getEmail(), user.getId());
        return AuthResponseDto.bearer(token, toDto(user));
    }

    @Override
    @Transactional(readOnly = true)
    public User authenticate(String email, String rawPassword) {
        User user = userRepository.findByEmail(email.trim().toLowerCase()).orElse(null);
        if (user == null || !passwordEncoder.matches(rawPassword, user.getPassword())) {
            return null;
        }
        return user;
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponseDto getProfile() {
        String email = SecurityUtils.getCurrentUserEmail();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException("User not found: " + email));
        return toDto(user);
    }

    @Override
    public String generateTokenFor(User user) {
        return jwtUtil.generateToken(user.getEmail(), user.getId());
    }

    private UserResponseDto toDto(User user) {
        return new UserResponseDto(user.getId(), user.getName(), user.getEmail(), user.getPhone(), user.getCreatedAt());
    }
}
