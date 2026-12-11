package com.ureclive.urec_live_backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AccountMediaDeletionJob {
    private static final Logger log = LoggerFactory.getLogger(AccountMediaDeletionJob.class);
    private final JdbcTemplate jdbc;
    private final MediaStorage storage;

    public AccountMediaDeletionJob(JdbcTemplate jdbc, MediaStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void purge() {
        for (String key : jdbc.queryForList("select storage_key from account_media_deletions", String.class)) {
            try {
                storage.delete(key);
                jdbc.update("delete from account_media_deletions where storage_key = ?", key);
            } catch (RuntimeException exception) {
                log.warn("Account media cleanup failed and will be retried ({})", exception.getClass().getSimpleName());
            }
        }
    }
}
