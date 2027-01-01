package com.challazo.auth.internal.dto;

/** Whether a Profile Password is stored, and whether it is still the default 12345678. */
public record ProfilePasswordStatusResponse(boolean configured, boolean isDefault) {
}