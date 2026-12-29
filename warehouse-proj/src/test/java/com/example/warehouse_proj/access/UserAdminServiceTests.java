package com.example.warehouse_proj.access;

import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.identity.AppUser;
import com.example.warehouse_proj.identity.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Which accounts can be deleted (everyone except admins and yourself), how approval can be changed, and that only an
 * admin can change an admin account or grant the admin role.
 */
class UserAdminServiceTests {

    private AppUserRepository users;
    private RoleRepository roles;
    private UserAdminService service;

    @BeforeEach
    void setUp() {
        users = mock(AppUserRepository.class);
        roles = mock(RoleRepository.class);
        service = new UserAdminService(
                users, roles, mock(PasswordEncoder.class), mock(AuditLogService.class),
                new com.example.warehouse_proj.common.PaginationService());
    }

    private AppUser userWithRole(String roleName, boolean system) {
        AppUser user = new AppUser("Test", "User", roleName + "@example.com", "hash");
        user.setRole(new Role(roleName, null, system));
        when(users.findByIdAndActiveTrue(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void adminAccountsCannotBeDeleted() {
        AppUser admin = userWithRole(AccessCatalog.ADMIN, true);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.delete(admin.getId()));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(admin.isActive(), "the admin must still be active");
    }

    @Test
    void otherAccountsAreSoftDeleted() {
        AppUser viewer = userWithRole(AccessCatalog.VIEWER, true);

        service.delete(viewer.getId());

        assertFalse(viewer.isActive());
        assertEquals(null, viewer.getRefreshToken(), "a deleted user is signed out everywhere");
    }

    // ---- approval ----

    private void signedInAs(AppUser who) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(who.getId().toString(), null, List.of()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void approvingAUserLetsThemSignIn() {
        AppUser viewer = userWithRole(AccessCatalog.VIEWER, true);
        assertFalse(viewer.isApproved(), "new accounts start unapproved");

        UserDtos.Response response = service.setApproval(viewer.getId(), true);

        assertTrue(viewer.isApproved());
        assertTrue(response.approved());
    }

    @Test
    void withdrawingApprovalSignsTheUserOut() {
        AppUser viewer = userWithRole(AccessCatalog.VIEWER, true);
        viewer.setApproved(true);
        viewer.setRefreshToken("hash");

        service.setApproval(viewer.getId(), false);

        assertFalse(viewer.isApproved());
        assertEquals(null, viewer.getRefreshToken());
    }

    @Test
    void youCannotWithdrawYourOwnApproval() {
        AppUser me = userWithRole(AccessCatalog.VIEWER, true);
        me.setApproved(true);
        signedInAs(me);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.setApproval(me.getId(), false));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(me.isApproved());
    }

    @Test
    void theLastApprovedAdminCannotLoseApproval() {
        signedInAs(userWithRole(AccessCatalog.ADMIN, true));
        AppUser admin = userWithRole(AccessCatalog.ADMIN, true);
        admin.setApproved(true);
        when(users.countByRoleIdAndActiveTrueAndApprovedTrue(admin.getRole().getId())).thenReturn(1L);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.setApproval(admin.getId(), false));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(admin.isApproved());
    }

    @Test
    void anAdminCanLoseApprovalWhileAnotherApprovedAdminRemains() {
        signedInAs(userWithRole(AccessCatalog.ADMIN, true));
        AppUser admin = userWithRole(AccessCatalog.ADMIN, true);
        admin.setApproved(true);
        when(users.countByRoleIdAndActiveTrueAndApprovedTrue(admin.getRole().getId())).thenReturn(2L);

        service.setApproval(admin.getId(), false);

        assertFalse(admin.isApproved());
    }

    @Test
    void anAdminAddedWithoutApprovalIsNotCountedOnWhenOthersAreChanged() {
        signedInAs(userWithRole(AccessCatalog.ADMIN, true));
        AppUser pending = userWithRole(AccessCatalog.ADMIN, true);
        // Never approved, so withdrawing again is a no-op and must not trip the "last admin" rule.
        when(users.countByRoleIdAndActiveTrueAndApprovedTrue(pending.getRole().getId())).thenReturn(1L);

        service.setApproval(pending.getId(), false);

        assertFalse(pending.isApproved());
    }

    @Test
    void aCustomRoleNamedAdminIsNotTreatedAsTheAdminRole() {
        // Only the standard (system) admin role is protected; a role someone created is not.
        AppUser lookalike = userWithRole("admin", false);

        service.delete(lookalike.getId());

        assertFalse(lookalike.isActive());
    }

    // ---- only admins manage admins ----

    /** Someone with a custom role, which may have been given every users permission. */
    private void signedInAsUserManager() {
        signedInAs(userWithRole("user manager", false));
    }

    private Role storedRole(String name) {
        Role role = new Role(name, null, true);
        when(roles.findByIdAndActiveTrue(role.getId())).thenReturn(Optional.of(role));
        return role;
    }

    private static UserDtos.Request request(Role role) {
        return new UserDtos.Request("New", "Name", "new@example.com", "new-password", role.getId(), null);
    }

    private static void assertForbidden(Executable change) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, change);
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
    }

    @Test
    void onlyAnAdminCanEditAnAdminAccount() {
        AppUser admin = userWithRole(AccessCatalog.ADMIN, true);
        Role viewer = storedRole(AccessCatalog.VIEWER);
        signedInAsUserManager();

        assertForbidden(() -> service.update(admin.getId(), request(viewer)));

        assertEquals("admin@example.com", admin.getEmail());
        assertEquals("hash", admin.getPasswordHash());
        assertTrue(admin.getRole().isAdmin());
    }

    @Test
    void onlyAnAdminCanChangeAnAdminsApproval() {
        AppUser admin = userWithRole(AccessCatalog.ADMIN, true);
        signedInAsUserManager();

        assertForbidden(() -> service.setApproval(admin.getId(), true));

        assertFalse(admin.isApproved());
    }

    @Test
    void onlyAnAdminCanGiveSomeoneTheAdminRole() {
        AppUser viewer = userWithRole(AccessCatalog.VIEWER, true);
        Role admin = storedRole(AccessCatalog.ADMIN);
        signedInAsUserManager();

        assertForbidden(() -> service.update(viewer.getId(), request(admin)));
        assertForbidden(() -> service.create(request(admin)));

        assertFalse(viewer.getRole().isAdmin());
        verify(users, never()).save(any());
    }

    @Test
    void anAdminCanGiveSomeoneTheAdminRole() {
        AppUser viewer = userWithRole(AccessCatalog.VIEWER, true);
        Role admin = storedRole(AccessCatalog.ADMIN);
        signedInAs(userWithRole(AccessCatalog.ADMIN, true));

        service.update(viewer.getId(), request(admin));

        assertTrue(viewer.getRole().isAdmin());
    }
}
