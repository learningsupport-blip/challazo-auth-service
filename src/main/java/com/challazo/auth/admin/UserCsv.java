package com.challazo.auth.admin;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import com.challazo.auth.user.dto.UserResponse;

/** The Student Management CSV, same columns and rules as challazo-backend. */
final class UserCsv {

    static final List<String> HEADERS = List.of("Student ID", "First Name", "Last Name", "Full Name", "Email",
            "Mobile No", "College Type", "NIAT ID", "College ID", "University", "University ID",
            "University Location", "Batch", "Batch ID", "Team Name", "Team Leader", "Team Members",
            "Approval Status", "Email Verified", "Phone Verified", "Registered At", "Last Updated At", "Product");

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private UserCsv() {
    }

    /** UTF-8 with a BOM so Excel reads it right; CRLF line ends. */
    static String write(List<UserResponse> users) {
        StringBuilder out = new StringBuilder("﻿");
        row(out, HEADERS);
        for (UserResponse u : users) {
            row(out, java.util.Arrays.asList(
                    text(u.id()), u.firstName(), u.lastName(), u.name(), u.email(), u.mobileNo(),
                    u.collegeType() == null ? null : u.collegeType().label(), u.niatId(), u.collegeId(),
                    u.university(), text(u.universityId()), u.universityLocation(), u.batchName(), text(u.batchId()),
                    u.teamName(), u.teamLeaderName(), "",
                    u.approvalStatus() == null ? null : u.approvalStatus().value(),
                    yesNo(u.emailVerified()), yesNo(u.phoneVerified()),
                    timestamp(u.createdAt()), timestamp(u.updatedAt()), u.productName()));
        }
        return out.toString();
    }

    private static void row(StringBuilder out, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(quote(cell(cells.get(i))));
        }
        out.append("\r\n");
    }

    /** Empty stays empty. A leading formula character gets a ' so Excel shows it as text. */
    static String cell(String value) {
        if (value == null) {
            return "";
        }
        return !value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    }

    private static String quote(String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String yesNo(boolean value) {
        return value ? "Yes" : "No";
    }

    private static String timestamp(OffsetDateTime value) {
        return value == null ? null : value.format(TIMESTAMP);
    }
}
