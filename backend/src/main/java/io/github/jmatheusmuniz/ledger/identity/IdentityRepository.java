package io.github.jmatheusmuniz.ledger.identity;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class IdentityRepository {

    private final JdbcClient jdbc;

    public IdentityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long findIssuerAccountId() {
        return jdbc.sql("select id from account where kind = 'ISSUER'")
                .query(Long.class)
                .single();
    }

    public UUID insertUser(String handle, String displayName, String passwordHash) {
        return jdbc.sql("""
                insert into app_user (handle, display_name, password_hash)
                values (:handle, :displayName, :passwordHash)
                returning id
                """)
                .param("handle", handle)
                .param("displayName", displayName)
                .param("passwordHash", passwordHash)
                .query(UUID.class)
                .single();
    }

    public long insertCustomerAccount(UUID userId) {
        return jdbc.sql("""
                insert into account (user_id, kind)
                values (:userId, 'CUSTOMER')
                returning id
                """)
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    public Optional<UserAccountRecord> findByHandle(String handle) {
        return jdbc.sql("""
                select u.id as user_id,
                       a.id as account_id,
                       u.handle,
                       u.password_hash
                  from app_user u
                  join account a on a.user_id = u.id
                 where u.handle = :handle
                   and a.kind = 'CUSTOMER'
                """)
                .param("handle", handle)
                .query((rs, rowNum) -> new UserAccountRecord(
                        rs.getObject("user_id", UUID.class),
                        rs.getLong("account_id"),
                        rs.getString("handle"),
                        rs.getString("password_hash")
                ))
                .optional();
    }

    public Optional<UserProfile> findProfileByUserId(UUID userId) {
        return jdbc.sql("""
                select u.handle,
                       u.display_name,
                       a.balance_cents,
                       (u.password_hash is null) as demo
                  from app_user u
                  join account a on a.user_id = u.id
                 where u.id = :userId
                   and a.kind = 'CUSTOMER'
                """)
                .param("userId", userId)
                .query((rs, rowNum) -> new UserProfile(
                        rs.getString("handle"),
                        rs.getString("display_name"),
                        rs.getLong("balance_cents"),
                        rs.getBoolean("demo")
                ))
                .optional();
    }

    public List<ContactView> findBuiltInContacts(UUID excludeUserId) {
        return jdbc.sql("""
                select handle, display_name
                  from app_user
                 where handle in ('ana', 'bruno', 'carla')
                   and id <> :excludeUserId
                 order by handle
                """)
                .param("excludeUserId", excludeUserId)
                .query((rs, rowNum) -> new ContactView(
                        rs.getString("handle"),
                        rs.getString("display_name")
                ))
                .list();
    }

    public Optional<ContactView> findRecipientByHandle(String handle) {
        return jdbc.sql("""
                select u.handle, u.display_name
                  from app_user u
                  join account a on a.user_id = u.id
                 where u.handle = :handle
                   and a.kind = 'CUSTOMER'
                """)
                .param("handle", handle)
                .query((rs, rowNum) -> new ContactView(
                        rs.getString("handle"),
                        rs.getString("display_name")
                ))
                .optional();
    }

    public Optional<Long> findCustomerAccountIdByHandle(String handle) {
        return jdbc.sql("""
                select a.id
                  from app_user u
                  join account a on a.user_id = u.id
                 where u.handle = :handle
                   and a.kind = 'CUSTOMER'
                """)
                .param("handle", handle)
                .query(Long.class)
                .optional();
    }

    public record UserAccountRecord(UUID userId, long accountId, String handle, String passwordHash) {
    }

    public record UserProfile(String handle, String displayName, long balanceCents, boolean demo) {
    }

    public record ContactView(String handle, String displayName) {
    }
}
