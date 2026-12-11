package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.CommunityMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommunityMessageRepository extends JpaRepository<CommunityMessage, Long> {

    /** One page of history, newest first: messages older than {@code beforeId} (Long.MAX_VALUE for the latest). */
    @Query("""
            select m from CommunityMessage m where m.id < :beforeId
              and (:mediaEnabled = true or m.kind = com.ureclive.urec_live_backend.entity.MessageKind.TEXT)
              and not exists (
                select b from ChatBlock b where (b.blockerUsername = :viewer and b.blockedUsername = m.senderUsername)
                  or (b.blockedUsername = :viewer and b.blockerUsername = m.senderUsername)
              )
            order by m.id desc
            """)
    List<CommunityMessage> findVisiblePage(String viewer, Long beforeId, boolean mediaEnabled, Pageable page);

    Optional<CommunityMessage> findFirstBySenderUsernameAndClientId(String senderUsername, String clientId);
}
