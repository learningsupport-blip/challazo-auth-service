package com.challazo.auth.auth.dto;

import com.challazo.auth.product.ProductCategory;

/**
 * mobile_verification_required is always false: phone OTP is not part of this service.
 * NIAT students also send university_id, batch_id and niat_id on complete.
 */
public record StudentProfileStartResponse(
        String sessionId,
        String mobileNumber,
        boolean mobileVerificationRequired,
        ProductCategory productCategory) {
}
