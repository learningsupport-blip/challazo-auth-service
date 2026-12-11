package com.challazo.auth.auth.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/**
 * Student sign-up, challazo-backend's V2 short form: name, email, password and product.
 * product_id is required when is_nxtwave_student is true; otherwise the General product is
 * used. Mobile, campus, batch and NIAT ID come later on the first-login profile.
 */
public record RegisterCompleteRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @NotBlank @Email @Size(max = 320) String email,
        @NotNull Boolean isNxtwaveStudent,
        @Size(max = 64) String productId,
        @NotNull @StrongPassword String password,
        @NotNull(message = "confirm_password is required") String confirmPassword,
        // Old long-form (V1) fields. Not accepted here, as in challazo-backend's V2.
        String universityId,
        String batchId,
        String niatId,
        String collegeId,
        String mobileNumber) {

    @AssertTrue(message = "Password and confirm password do not match")
    public boolean isConfirmPasswordMatching() {
        return password == null || confirmPassword == null || password.equals(confirmPassword);
    }

    /** Long-form (V1) fields that were sent; they must go on profile completion instead. */
    public List<String> longFormFieldsSent() {
        List<String> sent = new ArrayList<>();
        if (Emails.clean(universityId) != null) sent.add("university_id");
        if (Emails.clean(batchId) != null) sent.add("batch_id");
        if (Emails.clean(niatId) != null) sent.add("niat_id");
        if (Emails.clean(collegeId) != null) sent.add("college_id");
        if (Emails.clean(mobileNumber) != null) sent.add("mobile_number");
        return sent;
    }
}
