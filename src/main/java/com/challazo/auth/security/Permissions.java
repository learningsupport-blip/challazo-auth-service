package com.challazo.auth.security;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Permission keys and the {@code @PreAuthorize} rules that use them.
 *
 * Same keys as challazo-backend's access_service. Built-in ADMIN and SUPER_ADMIN may
 * call every admin endpoint; a custom staff role needs the endpoint's permission.
 * The JWT turns the user's role into ROLE_xxx and each permission into a plain authority.
 */
public final class Permissions {

    public static final String OVERVIEW = "overview";
    public static final String STUDENT_MANAGEMENT = "student_management";
    public static final String EVALUATOR_MANAGEMENT = "evaluator_management";
    public static final String PRODUCT_MANAGEMENT = "product_management";
    public static final String UNIVERSITY_MANAGEMENT = "university_management";
    public static final String BATCH_MANAGEMENT = "batch_management";
    /** Super Admin only, never assignable. */
    public static final String APPLICATION_SETTINGS = "application_settings";
    public static final String ROLE_MANAGEMENT = "role_management";

    /** One checkbox on the Super Admin role form. */
    public record Option(String key, String label, String group) {
    }

    /** Areas a custom role (and the built-in Admin) can be given, in display order. */
    public static final List<Option> ASSIGNABLE = List.of(
            new Option(OVERVIEW, "Overview", "Administration"),
            new Option("submissions", "Submissions", "Administration"),
            new Option("hackathons", "Hackathons", "Administration"),
            new Option("themes", "Themes", "Administration"),
            new Option("requirements", "Requirements", "Administration"),
            new Option("video_analysis", "Video Analysis", "Administration"),
            new Option("analysis", "Analysis", "Administration"),
            new Option(STUDENT_MANAGEMENT, "Student Management", "General Management"),
            new Option(EVALUATOR_MANAGEMENT, "Evaluator Management", "General Management"),
            new Option(UNIVERSITY_MANAGEMENT, "University Management", "General Management"),
            new Option(BATCH_MANAGEMENT, "Batch Management", "General Management"),
            new Option(PRODUCT_MANAGEMENT, "Product Management", "General Management"));

    public static final List<String> ASSIGNABLE_KEYS = ASSIGNABLE.stream().map(Option::key).toList();

    public static final Set<String> ASSIGNABLE_KEY_SET = Set.copyOf(ASSIGNABLE_KEYS);

    /** What a Super Admin holds: every assignable key plus the two Super Admin areas. */
    public static final List<String> ALL = java.util.stream.Stream
            .concat(ASSIGNABLE_KEYS.stream(), java.util.stream.Stream.of(APPLICATION_SETTINGS, ROLE_MANAGEMENT))
            .collect(Collectors.toUnmodifiableList());

    private static final String ADMIN = "hasAnyRole('ADMIN','SUPER_ADMIN')";

    public static final String CAN_MANAGE_PRODUCTS = ADMIN + " or hasAuthority('" + PRODUCT_MANAGEMENT + "')";
    public static final String CAN_MANAGE_UNIVERSITIES = ADMIN + " or hasAuthority('" + UNIVERSITY_MANAGEMENT + "')";
    public static final String CAN_MANAGE_BATCHES = ADMIN + " or hasAuthority('" + BATCH_MANAGEMENT + "')";
    public static final String CAN_MANAGE_STUDENTS = ADMIN + " or hasAuthority('" + STUDENT_MANAGEMENT + "')";
    public static final String CAN_MANAGE_EVALUATORS = ADMIN + " or hasAuthority('" + EVALUATOR_MANAGEMENT + "')";
    /** The Overview screen counts users from these reads, so overview may call them too. */
    public static final String CAN_READ_STUDENTS = CAN_MANAGE_STUDENTS + " or hasAuthority('" + OVERVIEW + "')";
    public static final String CAN_READ_EVALUATORS = CAN_MANAGE_EVALUATORS + " or hasAuthority('" + OVERVIEW + "')";
    /** /admin/overview: in challazo-backend it maps to the overview permission. */
    public static final String CAN_VIEW_OVERVIEW = ADMIN + " or hasAuthority('" + OVERVIEW + "')";
    public static final String SUPER_ADMIN = "hasRole('SUPER_ADMIN')";

    private Permissions() {
    }
}
