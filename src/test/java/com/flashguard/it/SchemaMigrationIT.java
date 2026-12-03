package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * The Flyway schema itself rejects invalid data, independently of the application. The application
 * context starting at all also proves that Hibernate validated the entities against this schema.
 */
class SchemaMigrationIT extends IntegrationTestSupport {

    private static final int CHECK_VIOLATION = 3819;
    private static final int DUPLICATE_KEY = 1062;
    private static final int FOREIGN_KEY_VIOLATION = 1452;

    @Test
    void migrationIsApplied() {
        assertThat(jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank", String.class))
                .containsExactly("1", "2");
    }

    @Test
    void negativeStockIsRejectedByTheDatabase() {
        assertMySqlError(CHECK_VIOLATION, () -> insertProduct(uniqueSku(), -1, "ACTIVE"));
    }

    @Test
    void unknownStatusIsRejectedByTheDatabase() {
        assertMySqlError(CHECK_VIOLATION, () -> insertProduct(uniqueSku(), 1, "DELETED"));
    }

    @Test
    void duplicateSkuIsRejectedByTheDatabase() {
        String sku = uniqueSku();
        insertProduct(sku, 1, "ACTIVE");
        assertMySqlError(DUPLICATE_KEY, () -> insertProduct(sku, 1, "ACTIVE"));
    }

    @Test
    void stockCannotBeDecrementedBelowZeroEvenBySql() {
        long id = createProduct(1);
        assertMySqlError(CHECK_VIOLATION,
                () -> jdbc.update("UPDATE product SET stock_quantity = stock_quantity - 2 WHERE id = ?", id));
        assertThat(stockOf(id)).isEqualTo(1);
    }

    @Test
    void ordersNeedAPositiveQuantityAndAnExistingProduct() {
        long id = createProduct(5);
        assertMySqlError(CHECK_VIOLATION, () -> insertOrder(id, "schema-test", 0, null));
        assertMySqlError(FOREIGN_KEY_VIOLATION, () -> insertOrder(Long.MAX_VALUE, "schema-test", 1, null));
    }

    @Test
    void idempotencyKeysAreUniquePerCustomerAndOptional() {
        long id = createProduct(5);
        insertOrder(id, "alice", 1, null);
        insertOrder(id, "alice", 1, null); // several NULL keys are allowed
        insertOrder(id, "alice", 1, "schema-key-1");
        insertOrder(id, "bob", 1, "schema-key-1"); // another customer may use the same key (V2)
        assertMySqlError(DUPLICATE_KEY, () -> insertOrder(id, "alice", 1, "schema-key-1"));
    }

    private void insertProduct(String sku, int stock, String status) {
        jdbc.update("INSERT INTO product (sku, name, stock_quantity, status, version, created_at, updated_at) "
                + "VALUES (?, 'schema test', ?, ?, 0, NOW(6), NOW(6))", sku, stock, status);
    }

    private static String uniqueSku() {
        return "SCHEMA-" + UUID.randomUUID();
    }

    private void insertOrder(long productId, String customerId, int quantity, String key) {
        jdbc.update("INSERT INTO purchase_order (product_id, customer_id, quantity, idempotency_key, created_at) "
                + "VALUES (?, ?, ?, ?, NOW(6))", productId, customerId, quantity, key);
    }

    private static void assertMySqlError(int errorCode, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataAccessException.class)
                .satisfies(e -> assertThat(((SQLException) ((DataAccessException) e).getMostSpecificCause())
                        .getErrorCode()).isEqualTo(errorCode));
    }
}
