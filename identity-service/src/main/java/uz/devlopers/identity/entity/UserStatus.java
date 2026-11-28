package uz.devlopers.identity.entity;

/** ACTIVE users can log in; BLOCKED ones are refused at login and refresh (set by an administrator). */
public enum UserStatus {
    ACTIVE,
    BLOCKED
}
