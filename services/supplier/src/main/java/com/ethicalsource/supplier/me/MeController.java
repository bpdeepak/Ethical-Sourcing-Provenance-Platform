package com.ethicalsource.supplier.me;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers")
class MeController {

    @GetMapping("/me")
    MeResponse me(CurrentUser user) {
        var roles = user.roles().stream().map(Role::name).sorted().toList();
        return new MeResponse(user.userId(), roles, user.supplierId());
    }
}
