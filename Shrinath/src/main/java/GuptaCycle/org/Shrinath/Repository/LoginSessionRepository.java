package GuptaCycle.org.Shrinath.Repository;

import GuptaCycle.org.Shrinath.Model.LoginSession;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;

public interface LoginSessionRepository extends JpaRepository<LoginSession, String> {
    List<LoginSession> findTop10ByUserIdOrderByLoggedInDesc(Long userId);
    List<LoginSession> findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLoggedInDesc(Long userId, Instant now);

    @Query("select count(s) from LoginSession s, User u where s.userId=u.id and u.phoneNumber=:phone and s.id=:id and s.revoked=false and s.expiresAt>:now")
    long active(String id, String phone, Instant now);

    @Transactional
    @Modifying
    @Query("update LoginSession s set s.revoked=true where s.userId=:userId and (:id is null or s.id=:id)")
    int revoke(Long userId, String id);

    @Modifying
    @Query("update LoginSession s set s.pushEndpoint=null where s.pushEndpoint=:endpoint")
    void detach(String endpoint);

    void deleteByUserId(Long userId);
}
