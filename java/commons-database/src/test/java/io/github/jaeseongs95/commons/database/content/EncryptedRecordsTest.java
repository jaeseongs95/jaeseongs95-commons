// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.SecretSealException;
import io.github.jaeseongs95.commons.crypto.SecretSealFailure;
import io.github.jaeseongs95.commons.crypto.SecretSealer;
import io.github.jaeseongs95.commons.test.database.TestSealer;

/**
 * The cases of {@link EncryptedRecords}, the common path of the {@link Encrypted} columns, with a real AES-GCM sealer ({@link TestSealer}) and no database.
 *
 * <pre>
 * e1  sealed on write         the column of an encrypted component holds no plain text; the others are written as they are, in the record's order, in snake case or the declared column
 * e2  opened on read          the sealed value reads back as the original, the other components unchanged
 * e3  bound to its row        a value moved to another name or another bound value does not open (SecretSealException); the same row opens it
 * e5  null                    a null component is null written and read, a null row is a null row, a record with no encrypted component is returned as it is
 * e6  wrong declaration       a component that is not a String, a missing or encrypted or reserved bound component and a blank scope fail with the component named
 * e8  no sealer               an application without one fails when an encrypted value is written or read (never the clear value written)
 * e9  a bound null            a null bound component is refused when a value is sealed (the value would be bound to nothing)
 * </pre>
 */
@VeridgerKind("SEC")
class EncryptedRecordsTest {
    private static final LocalDateTime AT = LocalDateTime.of(2026, 1, 1, 0, 0);

    record Credential(@Nullable String id, @Nullable String fingerprint, @Encrypted(scope = "test.credential", name = "id", bind = "fingerprint") @Nullable String token,
            LocalDateTime createdAt) {
    }

    record Renamed(String id, @Encrypted(scope = "test.renamed", name = "id", column = "sealed") String secret) {
    }

    record Plain(String name, int itemCount) {
    }

    record NotText(String id, @Encrypted(scope = "test.bad", name = "id") int count) {
    }

    record NoName(@Encrypted(scope = "test.bad", name = "nobody") String value) {
    }

    record BoundToSealed(String id, @Encrypted(scope = "test.bad", name = "id") String first, @Encrypted(scope = "test.bad", name = "id", bind = "first") String second) {
    }

    record BoundToMissing(String id, @Encrypted(scope = "test.bad", name = "id", bind = "nothing") String value) {
    }

    record BoundToScope(String id, String scope, @Encrypted(scope = "test.bad", name = "id", bind = "scope") String value) {
    }

    record BlankScope(String id, @Encrypted(scope = " ", name = "id") String value) {
    }

    enum Region {
        NORTH {
            @Override
            public String toString() {
                return "up";
            }
        }
    }

    record Owner(UUID value) {
    }

    record Owned(Owner owner, Region region, long version, @Encrypted(scope = "test.owned", name = "owner", bind = {"region", "version"}) String secret) {
    }

    record Plainly(UUID owner, String region, long version, @Encrypted(scope = "test.owned", name = "owner", bind = {"region", "version"}) String secret) {
    }

    record BoundToTime(String id, LocalDateTime createdAt, @Encrypted(scope = "test.bad", name = "id", bind = "createdAt") String value) {
    }

    record NamedByList(List<String> id, @Encrypted(scope = "test.bad", name = "id") String value) {
    }

    record Pair(String left, String right) {
    }

    record BoundToTwoFields(String id, Pair pair, @Encrypted(scope = "test.bad", name = "id", bind = "pair") String value) {
    }

    record TwoOfOneColumn(String id, @Encrypted(scope = "test.bad", name = "id", column = "ID") String value) {
    }

    record TwoPlainOfOneColumn(String userId, String user_id) {
    }

    private static EncryptedRecords withSealer() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("sealer", new TestSealer());
        return new EncryptedRecords(beans.getBeanProvider(SecretSealer.class));
    }

    private static EncryptedRecords withoutSealer() {
        return new EncryptedRecords(new StaticListableBeanFactory().getBeanProvider(SecretSealer.class));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0173")
    void e1TheColumnOfAnEncryptedComponentHoldsNoPlainText() {
        EncryptedRecords records = withSealer();
        Map<String, @Nullable Object> columns = records.columns(new Credential("a", "fp1", "sk-plain-secret", AT));
        assertEquals(List.of("id", "fingerprint", "token", "created_at"), new ArrayList<>(columns.keySet()));
        assertEquals("a", columns.get("id"));
        assertEquals("fp1", columns.get("fingerprint"));
        assertEquals(AT, columns.get("created_at"));
        String sealed = (String) Objects.requireNonNull(columns.get("token"));
        assertNotEquals("sk-plain-secret", sealed);
        assertFalse(sealed.contains("sk-plain-secret"));
        assertEquals(List.of("id", "sealed"), new ArrayList<>(records.columns(new Renamed("a", "secret")).keySet()), "the declared column is the name written");
        assertEquals("b", records.columns(new Renamed("b", "other")).get("id"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0174")
    void e2ASealedValueReadsBackAsTheOriginal() {
        EncryptedRecords records = withSealer();
        LocalDateTime later = AT.plusDays(1);
        Credential original = new Credential("a", "fp1", "sk-plain-secret", later);
        String sealed = (String) Objects.requireNonNull(records.columns(original).get("token"));
        assertEquals(original, records.open(new Credential("a", "fp1", sealed, later), Credential.class));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0175")
    void e3AValueMovedToAnotherRowOrBoundValueDoesNotOpen() {
        EncryptedRecords records = withSealer();
        String sealed = (String) Objects.requireNonNull(records.columns(new Credential("a", "fp1", "sk-plain-secret", AT)).get("token"));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> records.open(new Credential("b", "fp1", sealed, AT), Credential.class)).failure(), "another name");
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> records.open(new Credential("a", "fp2", sealed, AT), Credential.class)).failure(), "another bound value");
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> records.open(new Credential("a", "fp1", "not-a-sealed-value", AT), Credential.class)).failure(), "malformed stored value");
        Credential opened = records.open(new Credential("a", "fp1", sealed, AT), Credential.class);
        assertNotNull(opened);
        assertEquals("sk-plain-secret", opened.token());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0176")
    void e5ANullStaysNullAndARecordWithNothingEncryptedIsReturnedAsItIs() {
        EncryptedRecords records = withSealer();
        assertNull(records.columns(new Credential("a", "fp1", null, AT)).get("token"));
        Credential opened = records.open(new Credential("a", "fp1", null, AT), Credential.class);
        assertNotNull(opened);
        assertNull(opened.token());
        assertNull(records.open(null, Credential.class));
        Plain plain = new Plain("p", 1);
        assertSame(plain, records.open(plain, Plain.class));
        assertEquals(List.of("name", "item_count"), new ArrayList<>(records.columns(plain).keySet()));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0177")
    @ValueSource(classes = {NotText.class, NoName.class, BoundToSealed.class, BoundToMissing.class, BoundToScope.class, BlankScope.class})
    void e6AWrongDeclarationFailsAndNamesItsRecord(Class<?> wrong) {
        EncryptedRecords records = withSealer();
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> records.check(wrong));
        assertTrue(refused.getMessage().contains(wrong.getName()), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0178")
    void e6TheFailureNamesTheComponentAndARightDeclarationPasses() {
        EncryptedRecords records = withSealer();
        assertTrue(assertThrows(IllegalStateException.class, () -> records.check(NotText.class)).getMessage().contains("NotText.count"));
        records.check(Credential.class);
        records.check(Plain.class);
        records.check(String.class);
    }

    // TODO-CASE a value bound to an enum and to a record of one component is bound to the constant's name and the component's text, not to their toString
    @Test
    void anEnumAndAWrapperAreBoundByTheirOwnText() {
        EncryptedRecords records = withSealer();
        UUID id = new UUID(1, 2);
        String sealed = (String) Objects.requireNonNull(records.columns(new Owned(new Owner(id), Region.NORTH, 7, "sk-plain-secret")).get("secret"));

        Plainly opened = records.open(new Plainly(id, "NORTH", 7, sealed), Plainly.class);

        assertNotNull(opened);
        assertEquals("sk-plain-secret", opened.secret());
    }

    // TODO-CASE a binding to a component whose text is not fixed is refused when the record is checked, with the record named
    @ParameterizedTest
    @ValueSource(classes = {BoundToTime.class, NamedByList.class, BoundToTwoFields.class})
    void aBoundComponentWithoutAFixedTextIsRefused(Class<?> wrong) {
        EncryptedRecords records = withSealer();
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> records.check(wrong));
        assertTrue(refused.getMessage().contains(wrong.getName()), refused.getMessage());
    }

    // TODO-CASE two components written to one column are refused, so that neither silently replaces the other
    @ParameterizedTest
    @ValueSource(classes = {TwoOfOneColumn.class, TwoPlainOfOneColumn.class})
    void twoComponentsOfOneColumnAreRefused(Class<?> wrong) {
        EncryptedRecords records = withSealer();
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> records.check(wrong));
        assertTrue(refused.getMessage().contains("column"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0179")
    void e8WithoutASealerNothingIsWrittenOrRead() {
        EncryptedRecords records = withoutSealer();
        IllegalStateException written = assertThrows(IllegalStateException.class, () -> records.columns(new Credential("a", "fp1", "sk-plain-secret", AT)));
        assertFalse(written.getMessage().contains("sk-plain-secret"));
        assertThrows(IllegalStateException.class, () -> records.open(new Credential("a", "fp1", "t1.x.y", AT), Credential.class));
        Plain opened = records.open(new Plain("q", 2), Plain.class);
        assertNotNull(opened);
        assertEquals("q", opened.name(), "a row with nothing encrypted needs no sealer");
        assertNull(records.columns(new Credential("a", "fp1", null, AT)).get("token"), "a null needs no sealer either");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0180")
    void e9ANullBoundComponentIsRefusedWhenAValueIsSealed() {
        EncryptedRecords records = withSealer();
        assertThrows(IllegalArgumentException.class, () -> records.columns(new Credential(null, "fp1", "x", AT)));
        assertThrows(IllegalArgumentException.class, () -> records.columns(new Credential("a", null, "x", AT)));
    }
}
