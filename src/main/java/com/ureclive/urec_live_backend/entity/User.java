package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "users")
public class User {
    @jakarta.persistence.ElementCollection
    @jakarta.persistence.CollectionTable(
            name = "user_gym_connections",
            joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "gym_id")
    private Set<Long> previousGymIds = new HashSet<>();

    public Set<Long> getPreviousGymIds() {
        return previousGymIds;
    }

    private Long connectedGymId;

    public Long getConnectedGymId() {
        return connectedGymId;
    }

    public void setConnectedGymId(Long value) {
        connectedGymId = value;
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(unique = true)
    private String googleSubject;

    @Column(unique = true)
    private String appleSubject;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(length = 4096)
    private String appleRefreshToken;

    public String getAppleSubject() { return appleSubject; }
    public void setAppleSubject(String value) { appleSubject = value; }
    public String getAppleRefreshToken() { return appleRefreshToken; }
    public void setAppleRefreshToken(String value) { appleRefreshToken = value; }

    @ManyToMany(
            fetch = jakarta.persistence.FetchType.EAGER,
            cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @JoinTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    @Column(nullable = false)
    private Boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "varchar(10) default 'PRIVATE'")
    private ProfileVisibility profileVisibility = ProfileVisibility.PRIVATE;

    @Column(length = 300)
    private String bio;

    @Column(updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public User() {}

    public User(String username, String email, String password) {
        this.username = username;
        this.email = email;
        this.password = password;
    }

    @Column(length = 100)
    private String activeMattConversation;

    public String getActiveMattConversation() {
        return activeMattConversation;
    }

    public void setActiveMattConversation(String conversation) {
        activeMattConversation = conversation;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getGoogleSubject() {
        return googleSubject;
    }

    public void setGoogleSubject(String googleSubject) {
        this.googleSubject = googleSubject;
    }

    public Set<Role> getRoles() {
        return roles;
    }

    public void setRoles(Set<Role> roles) {
        this.roles = roles;
    }

    public void addRole(Role role) {
        this.roles.add(role);
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public String getBio() {
        return bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public enum ProfileVisibility {
        PRIVATE,
        PUBLIC
    }
}
