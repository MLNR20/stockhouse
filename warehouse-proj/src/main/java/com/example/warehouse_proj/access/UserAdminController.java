package com.example.warehouse_proj.access;

import org.springframework.web.bind.annotation.ModelAttribute;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.access.AccessDtos.ApprovalRequest;
import com.example.warehouse_proj.access.AccessDtos.UserRequest;
import com.example.warehouse_proj.access.AccessDtos.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/users")
public class UserAdminController {

    private final UserAdminService service;

    public UserAdminController(UserAdminService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('users:view')")
    public List<UserResponse> list() {
        return service.list();
    }

    /** Paged: GET /api/users/page?page=0&size=10&search=ann */
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('users:view')")
    public PageResponse<UserResponse> page(@ModelAttribute PageQuery query) {
        return service.page(query);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('users:create')")
    public UserResponse create(@Valid @RequestBody UserRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('users:update')")
    public UserResponse update(@PathVariable UUID id, @Valid @RequestBody UserRequest request) {
        return service.update(id, request);
    }

    /** Approve a user so they can sign in, or withdraw that approval (which signs them out). */
    @PutMapping("/{id}/approval")
    @PreAuthorize("hasAuthority('users:update')")
    public UserResponse setApproval(@PathVariable UUID id, @Valid @RequestBody ApprovalRequest request) {
        return service.setApproval(id, request.approved());
    }

    /** Soft delete: the user can no longer sign in. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('users:delete')")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
