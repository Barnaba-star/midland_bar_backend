package com.midland.bar.Bar.Dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** Staff Sell keypad: a staff member who forgot their code, picked by name, with a manager's login approving. */
@Data
public class StaffCodeResetDTO {
    @NotBlank(message = "Chagua mhudumu")
    private String staffUid;

    @NotBlank(message = "Weka username ya meneja")
    private String username;

    @NotBlank(message = "Weka neno la siri la meneja")
    private String password;
}
