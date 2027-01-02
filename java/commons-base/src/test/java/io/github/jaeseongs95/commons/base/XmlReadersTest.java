// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ChildJvm;

@VeridgerKind("SEC")
class XmlReadersTest {

    /** The character data of a document, which is where a replaced entity would show. */
    private static String text(String document) throws XMLStreamException {
        XMLStreamReader reader = XmlReaders.newFactory().createXMLStreamReader(new StringReader(document));
        try {
            StringBuilder text = new StringBuilder();
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA || event == XMLStreamConstants.SPACE) {
                    text.append(reader.getText());
                }
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }

    // TODO-CASE an entity that a document type declares, inside the document or in an outside file, is never replaced
    @Test
    void noEntityOfADocumentTypeIsReplaced(@TempDir Path folder) throws IOException, XMLStreamException {
        Path outside = Files.writeString(folder.resolve("outside.txt"), "outside-secret");

        assertThat(text("<!DOCTYPE r [<!ENTITY in \"inside-secret\">]><r>before&in;after</r>")).isEqualTo("beforeafter");
        assertThat(text("<!DOCTYPE r [<!ENTITY out SYSTEM \"" + outside.toUri() + "\">]><r>before&out;after</r>")).isEqualTo("beforeafter");
        assertThatThrownBy(() -> text("<!DOCTYPE r [<!ENTITY in \"inside-secret\">]><r a=\"&in;\"/>")).isInstanceOf(XMLStreamException.class);
    }

    // TODO-CASE the factory states no document type, no external entity, no replacement and no outside access, and is a new one each time
    @Test
    void theFactoryStatesItsSettingsAndIsItsOwn() {
        XMLInputFactory factory = XmlReaders.newFactory();

        assertThat(factory.getProperty(XMLInputFactory.SUPPORT_DTD)).isEqualTo(false);
        assertThat(factory.getProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES)).isEqualTo(false);
        assertThat(factory.getProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES)).isEqualTo(false);
        assertThat(factory.getProperty(XMLConstants.ACCESS_EXTERNAL_DTD)).isEqualTo("");
        assertThat(factory.getProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA)).isEqualTo("");
        assertThat(XmlReaders.newFactory()).isNotSameAs(factory);
    }

    // TODO-CASE a system property that names another StAX implementation does not change the one used
    @Test
    void theImplementationOfTheJdkIsUsedWhateverTheSystemPropertyNames() throws IOException, InterruptedException {
        ChildJvm.Result child = ChildJvm.running(Probe.class).jvmOptions("-Djavax.xml.stream.XMLInputFactory=no.such.Factory").run();

        assertThat(child.exitCode()).as(child.output()).isZero();
        assertThat(child.output()).contains(XMLInputFactory.newDefaultFactory().getClass().getName());
    }

    /** Runs in a JVM of its own, whose system properties no other test sees. */
    static final class Probe {
        private Probe() {
        }

        public static void main(String[] arguments) {
            System.out.println(XmlReaders.newFactory().getClass().getName());
        }
    }
}
