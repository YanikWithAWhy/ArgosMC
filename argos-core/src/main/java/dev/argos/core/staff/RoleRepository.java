package dev.argos.core.staff;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The staff roles Managers define. */
@Repository
public class RoleRepository {

    private static final String SELECT = "SELECT id, name, rank, permissions, owner, second_approval, rules::text AS rules FROM staff_roles";

    private final JdbcClient jdbc;

    public RoleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Most senior first. */
    public List<Role> all() {
        return jdbc.sql(SELECT + " ORDER BY owner DESC, rank DESC, name").query(RoleRepository::map).list();
    }

    public Optional<Role> find(long id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(RoleRepository::map).optional();
    }

    /** By name, ignoring case, spaces, - and _, so {@code senior_moderator} finds "Senior Moderator". */
    public Optional<Role> findByName(String name) {
        String wanted = normalize(name);
        return all().stream().filter(role -> normalize(role.name()).equals(wanted)).findFirst();
    }

    public Role owner() {
        return jdbc.sql(SELECT + " WHERE owner").query(RoleRepository::map).single();
    }

    public int members(long id) {
        return jdbc.sql("SELECT count(*) FROM staff WHERE role_id = ? AND status = 'ACTIVE'").param(id)
                .query(Integer.class).single();
    }

    /** The part of the role's permission node after {@code argos.role.}; Manager has none. */
    public Optional<String> node(long id) {
        return jdbc.sql("SELECT node FROM staff_roles WHERE id = ? AND node IS NOT NULL").param(id)
                .query(String.class).optional();
    }

    /** The role with this node, the part after {@code argos.role.}. */
    public Optional<Role> findByNode(String node) {
        return jdbc.sql(SELECT + " WHERE node = ?").param(node).query(RoleRepository::map).optional();
    }

    long create(String name, int rank, Set<Permission> permissions, String node) {
        return jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, node) VALUES (?, ?, ?::text[], ?) RETURNING id
                """)
                .params(name, rank, array(permissions), node)
                .query(Long.class)
                .single();
    }

    void update(long id, String name, Set<Permission> permissions, String node) {
        jdbc.sql("UPDATE staff_roles SET name = ?, permissions = ?::text[], node = ? WHERE id = ? AND NOT owner")
                .params(name, array(permissions), node, id)
                .update();
    }

    void rename(long id, String name) {
        jdbc.sql("UPDATE staff_roles SET name = ? WHERE id = ?").params(name, id).update();
    }

    void rank(long id, int rank) {
        jdbc.sql("UPDATE staff_roles SET rank = ? WHERE id = ?").params(rank, id).update();
    }

    /** Lets go of the role in rows of former staff, who keep no role anyway. */
    void detach(long id) {
        jdbc.sql("UPDATE staff SET role_id = NULL, status = 'LOCKED' WHERE role_id = ? AND status <> 'ACTIVE'")
                .param(id).update();
    }

    void delete(long id) {
        jdbc.sql("DELETE FROM staff_roles WHERE id = ? AND NOT owner").param(id).update();
    }

    static Role map(ResultSet rs, int row) throws SQLException {
        return new Role(rs.getLong("id"), rs.getString("name"), rs.getInt("rank"),
                permissionsOf(rs.getArray("permissions")), rs.getBoolean("owner"), rs.getBoolean("second_approval"),
                RoleRules.fromJson(rs.getString("rules")));
    }

    void rules(long id, RoleRules rules) {
        jdbc.sql("UPDATE staff_roles SET rules = ?::jsonb WHERE id = ? AND NOT owner").params(rules.toJson().toString(), id)
                .update();
    }

    void secondApproval(long id, boolean enabled) {
        jdbc.sql("UPDATE staff_roles SET second_approval = ? WHERE id = ? AND NOT owner").params(enabled, id).update();
    }

    public static Set<Permission> permissionsOf(Array array) throws SQLException {
        if (array == null) {
            return Set.of();
        }
        EnumSet<Permission> permissions = EnumSet.noneOf(Permission.class);
        Arrays.stream((String[]) array.getArray()).map(Permission::byKey).flatMap(Optional::stream).forEach(permissions::add);
        return permissions;
    }

    private static String array(Set<Permission> permissions) {
        return permissions.stream().map(Permission::key).sorted().collect(Collectors.joining(",", "{", "}"));
    }

    private static String normalize(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]", "");
    }
}
