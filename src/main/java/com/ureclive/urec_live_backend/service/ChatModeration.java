package com.ureclive.urec_live_backend.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChatModeration {
    private static final Pattern MARKS = Pattern.compile("[\\p{M}\\p{Cf}]");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private final JdbcTemplate jdbc;
    private final List<String> prohibitedPhrases;
    private final boolean mediaEnabled;

    public record Settings(List<String> blockedUsers, boolean mediaEnabled) {}

    public ChatModeration(JdbcTemplate jdbc,
            @Value("${chat.moderation.additional-phrases:}") String additionalPhrases,
            @Value("${chat.moderation.media-enabled:false}") boolean mediaEnabled) {
        this.jdbc = jdbc;
        this.mediaEnabled = mediaEnabled;
        List<String> defaults = List.of("kill yourself", "go kill yourself", "i will kill you",
                "i'll kill you", "i will rape you", "send nudes", "child pornography",
                "fuck", "motherfucker", "bitch", "faggot", "nigger", "kike");
        this.prohibitedPhrases = java.util.stream.Stream.concat(defaults.stream(), Arrays.stream(additionalPhrases.split(",")))
                .map(ChatModeration::normalize).filter(value -> !value.isBlank())
                .map(value -> " " + value + " ").distinct().toList();
    }

    private static String normalize(String text) {
        String plain = MARKS.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD)).replaceAll("");
        return SEPARATORS.matcher(plain).replaceAll(" ").trim();
    }

    public void checkText(String text) {
        String normalized = " " + normalize(text) + " ";
        if (prohibitedPhrases.stream().anyMatch(normalized::contains)) {
            throw new ChatSendException("CONTENT_REJECTED", "This message may violate the chat rules. Edit it and try again.");
        }
    }

    public boolean mediaEnabled() {
        return mediaEnabled;
    }

    public Settings settings(String username) {
        return new Settings(jdbc.queryForList("""
                select blocked_username from chat_blocks where blocker_username = ? order by blocked_username
                """, String.class, username), mediaEnabled);
    }

    @Transactional
    public void block(String username, String target) {
        if (username.equals(target)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // Lock both accounts in a consistent order, including when account deletion is in progress.
        var accounts = jdbc.queryForList("""
                select username from users where username in (?, ?) order by id for update
                """, String.class, username, target);
        if (!accounts.contains(username)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (!accounts.contains(target)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.update("""
                insert into chat_blocks (blocker_username, blocked_username)
                select ?, ? where not exists (
                    select 1 from chat_blocks where blocker_username = ? and blocked_username = ?
                )
                """, username, target, username, target);
    }

    @Transactional
    public void unblock(String username, String target) {
        jdbc.update("delete from chat_blocks where blocker_username = ? and blocked_username = ?", username, target);
    }

    public Set<String> excludedPeers(String username) {
        return Set.copyOf(jdbc.queryForList("""
                select blocked_username from chat_blocks where blocker_username = ?
                union
                select blocker_username from chat_blocks where blocked_username = ?
                """, String.class, username, username));
    }

    public boolean separated(String first, String second) {
        return !first.equals(second) && Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from chat_blocks
                    where (blocker_username = ? and blocked_username = ?)
                       or (blocker_username = ? and blocked_username = ?))
                """, Boolean.class, first, second, second, first));
    }
}
