// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import io.github.jaeseongs95.commons.crypto.SecretSealer;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.Encrypted;
import io.github.jaeseongs95.commons.database.content.EncryptedRecords;
import io.github.jaeseongs95.commons.test.database.TestSealer;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** A store's row records are its own: {@link EncryptedRecords}, in another package, takes a record that is not public, as Spring's row mappers do. */
@VeridgerKind("UNIT")
class EncryptedRecordsAccessTest {
    record Row(String id, @Encrypted(scope = "test.row", name = "id") String token) {
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0007")
    void aRecordThatIsNotPublicIsSealedAndOpened() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("sealer", new TestSealer());
        EncryptedRecords records = new EncryptedRecords(beans.getBeanProvider(SecretSealer.class), ContentColumnCodec.asWritten());
        Row row = new Row("a", "plain");

        assertEquals(row, records.open(records.seal(row, Row.class), Row.class));
    }
}
