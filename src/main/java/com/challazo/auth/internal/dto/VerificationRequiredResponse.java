package com.challazo.auth.internal.dto;

import java.util.List;

/** How many known, unverified accounts were marked, and the emails with no account here. */
public record VerificationRequiredResponse(int updated, List<String> notFound) {
}
