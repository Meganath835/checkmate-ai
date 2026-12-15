package com.checkmateai.auth;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

/** Loads accounts by email for Spring Security's password check. */
@Component
class AccountDetailsService implements UserDetailsService {

    static final List<GrantedAuthority> USER_ROLE = List.of(new SimpleGrantedAuthority("ROLE_USER"));

    /** Spring Security's view of an account during login. Never stored in the session. */
    record AccountDetails(AppUser user) implements UserDetails {

        @Override
        public Collection<? extends GrantedAuthority> getAuthorities() {
            return USER_ROLE;
        }

        @Override
        public String getPassword() {
            return user.getPasswordHash();
        }

        @Override
        public String getUsername() {
            return user.getEmail();
        }
    }

    private final AppUserRepository users;

    AccountDetailsService(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return users.findByEmail(AuthService.normalizeEmail(email))
                .map(AccountDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException("No account"));
    }
}
