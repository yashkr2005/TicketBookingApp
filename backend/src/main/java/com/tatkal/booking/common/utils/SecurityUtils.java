package com.tatkal.booking.common.utils;

import com.tatkal.booking.common.exception.BusinessException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Helpers for reading the authenticated user from the {@link SecurityContextHolder}
 * and for common date formatting.
 */
public final class SecurityUtils {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private SecurityUtils() {
    }

    /** Email of the currently authenticated user (JWT subject). */
    /** Whether the current authenticated user has the ADMIN role. */
    public static boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
    public static String getCurrentUserEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException("No authenticated user found");
        }
        return authentication.getName();
    }

    /** User id stashed by {@code JwtAuthenticationFilter} as authentication details. */
    public static Long getCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException("No authenticated user found");
        }
        if (authentication.getDetails() instanceof Long userId) {
            return userId;
        }
        throw new BusinessException("Authenticated user id is unavailable");
    }

    public static String formatTimestamp(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(TIMESTAMP_FORMAT);
    }
}
