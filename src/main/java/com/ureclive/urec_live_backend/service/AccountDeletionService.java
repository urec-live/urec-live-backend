package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.config.AccountWebSocketSessions.AccountDeleted;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountDeletionService {
    private final EntityManager entities;
    private final JdbcTemplate jdbc;
    private final AppleTokenService appleTokens;

    private final ApplicationEventPublisher events;

    public AccountDeletionService(EntityManager entities, JdbcTemplate jdbc, ApplicationEventPublisher events, AppleTokenService appleTokens) {
        this.entities = entities;
        this.jdbc = jdbc;
        this.events = events;
        this.appleTokens = appleTokens;
    }

    @Transactional
    public void delete(String username, long accountId) {
        User user = entities.find(User.class, accountId, LockModeType.PESSIMISTIC_WRITE);
        if (user == null || !user.getUsername().equals(username)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        // Revoke Apple authorization before deleting its only stored refresh token.
        appleTokens.revoke(user.getAppleRefreshToken());
        // These records use scalar ownership columns and are outside the User entity graph.
        removeChat(username);
        jdbc.update("delete from chat_blocks where blocker_username = ? or blocked_username = ?", username, username);
        jdbc.update("delete from workout_sets where session_id in (select id from workout_sessions where user_id = ?)", accountId);
        jdbc.update("delete from workout_sessions where user_id = ?", accountId);
        jdbc.update("delete from workout_day_sessions where user_id = ?", accountId);
        jdbc.update("""
                delete from day_plan_items where day_plan_id in (
                    select d.id from day_plans d join workout_plans p on d.plan_id = p.id where p.user_id = ?
                )
                """, accountId);
        jdbc.update("delete from day_plans where plan_id in (select id from workout_plans where user_id = ?)", accountId);
        jdbc.update("delete from workout_plans where user_id = ?", accountId);
        jdbc.update("delete from plan_switches where user_id = ?", accountId);
        jdbc.update("delete from exercise_notes where user_id = ?", accountId);
        jdbc.update("delete from user_badges where user_id = ?", accountId);
        jdbc.update("delete from user_league_scores where user_id = ?", accountId);
        jdbc.update("delete from workout_nudge_devices where user_id = ?", accountId);
        jdbc.update("delete from workout_friend_settings where user_id = ?", accountId);
        jdbc.update("delete from workout_friendships where first_id = ? or second_id = ? or requester_id = ?", accountId, accountId, accountId);
        // Retire custom exercises from discovery while preserving references in other members' records.
        jdbc.update("update exercise set owner_id = null, archived = true where owner_id = ?", accountId);
        jdbc.update("delete from equipment_issue_reports where reporter_id = ?", accountId);
        jdbc.update("delete from help_requests where member_id = ?", accountId);
        jdbc.update("update help_requests set staff_member_id = null where staff_member_id = ?", accountId);
        jdbc.update("delete from activity_log where username = ?", username);
        entities.remove(user);
        events.publishEvent(new AccountDeleted(accountId));
    }

    private void removeChat(String username) {
        jdbc.update("""
                insert into account_media_deletions (storage_key)
                select storage_key from chat_media where uploader_username = ? or id in (
                    select media_upload_id from direct_messages where recipient_username = ?
                )
                """, username, username);
        for (String table : new String[]{"chat_message_reactions", "chat_message_reports"}) {
            jdbc.update("delete from " + table + """
                     where (channel = 'COMMUNITY' and message_id in (
                         select id from community_messages where sender_username = ?
                     )) or (channel = 'DM' and message_id in (
                         select id from direct_messages where sender_username = ? or recipient_username = ?
                     ))
                    """, username, username, username);
        }
        jdbc.update("delete from chat_message_reactions where username = ?", username);
        jdbc.update("delete from chat_message_reports where reporter_username = ?", username);
        jdbc.update("update chat_message_reports set resolved_by = null where resolved_by = ?", username);
        jdbc.update("delete from community_messages where sender_username = ?", username);
        jdbc.update("""
                delete from chat_media where uploader_username = ? or id in (
                    select media_upload_id from direct_messages where recipient_username = ?
                )
                """, username, username);
        jdbc.update("delete from direct_messages where sender_username = ? or recipient_username = ?", username, username);
    }
}
