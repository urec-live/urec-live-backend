package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Storage objects to purge after the account transaction commits. */
@Entity
@Table(name = "account_media_deletions")
public class AccountMediaDeletion {
    @Id
    private String storageKey;

    protected AccountMediaDeletion() {}
}
