// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;

/**
 * The one way XML that another program wrote is read: StAX of the JDK, which processes no document type, resolves no external entity, replaces no entity reference and reaches no
 * outside address. It uses types of the JDK alone, so a build that compiles this file by itself can take it.
 */
public final class XmlReaders {

    private XmlReaders() {
    }

    /**
     * A new factory of the readers of the JDK. It is the JDK's own implementation ({@link XMLInputFactory#newDefaultFactory()}): neither the class path nor the system property
     * {@code javax.xml.stream.XMLInputFactory} puts another in its place. A reader of it gives a reference to an entity that a document declares in its content as an event of its
     * own, without the replacement text, and fails on one in an attribute value. Limits of depth and size are the caller's.
     *
     * @return a factory of its own, which the caller may set further
     */
    public static XMLInputFactory newFactory() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }
}
