package com.midland.bar.Config.Security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component("authChecker")
public class AuthChecker {
    public Boolean hasPermissionOrRoot(String permission){
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if(authentication == null)
            return false;
        boolean isRoot = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROOT"));
        boolean hasPermission = authentication.getAuthorities().stream()
                .anyMatch(grantedAuthority -> grantedAuthority.getAuthority().equals(permission));
        return  isRoot || hasPermission;
    }

    /** The permission, root, or one of these roles (e.g. the CEO may always remove a staff member - owner, 2026-12-04). */
    public Boolean hasPermissionOrRole(String permission, String... roles) {
        if (Boolean.TRUE.equals(hasPermissionOrRoot(permission)))
            return true;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null)
            return false;
        java.util.Set<String> wanted = java.util.Set.of(roles);
        return authentication.getAuthorities().stream().anyMatch(a -> wanted.contains(a.getAuthority()));
    }
}
