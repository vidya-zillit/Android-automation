package com.zillit.automation.core;

/**
 * Who is logged in on one device, read from the app (Settings header) at run
 * time — the module suites never hardcode users. {@code slot} is the role slot
 * the suite assigned the device to ("user1", "user2", …).
 */
public record DeviceUser(String slot, String udid, String name, String designation, boolean admin) {

    /** Same person (name + designation; the project has duplicate display names). */
    public boolean samePersonAs(DeviceUser o) {
        return o != null && name.equalsIgnoreCase(o.name) && designation.equalsIgnoreCase(o.designation);
    }

    @Override
    public String toString() {
        return name + (designation.isBlank() ? "" : " (" + designation + ")") + (admin ? " [admin]" : "")
                + " on " + udid;
    }
}
