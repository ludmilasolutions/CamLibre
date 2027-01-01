package com.camlibre.app.protocol.onvif;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Hardened XML/SOAP parser for ONVIF responses.
 * Defends against XXE, DTD entity expansion (Billion Laughs), oversized payloads,
 * and excessive element nesting depth across both Android and JVM XML parsers.
 */
public final class OnvifXmlSecurity {

    public static final int MAX_XML_BYTES = 512 * 1024; // 512 KB
    public static final int MAX_XML_DEPTH = 32;

    private OnvifXmlSecurity() {}

    public static Document parseSafeXml(byte[] rawBytes) throws IOException {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new IOException("Respuesta XML ONVIF vacía");
        }
        if (rawBytes.length > MAX_XML_BYTES) {
            throw new IOException("Respuesta XML ONVIF excede el límite seguro (" + MAX_XML_BYTES + " bytes)");
        }
        String text = new String(rawBytes, StandardCharsets.UTF_8);
        String upper = text.toUpperCase(Locale.US);
        if (upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")) {
            throw new IOException("XML rechazado por seguridad: contiene declaración DOCTYPE/ENTITY prohibida");
        }

        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setExpandEntityReferences(false);
            dbf.setXIncludeAware(false);
            dbf.setIgnoringComments(true);

            trySetFeature(dbf, XMLConstants.FEATURE_SECURE_PROCESSING, true);
            trySetFeature(dbf, "http://apache.org/xml/features/disallow-doctype-decl", true);
            trySetFeature(dbf, "http://xml.org/sax/features/external-general-entities", false);
            trySetFeature(dbf, "http://xml.org/sax/features/external-parameter-entities", false);
            trySetFeature(dbf, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

            DocumentBuilder builder = dbf.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.ErrorHandler() {
                @Override public void warning(org.xml.sax.SAXParseException e) {}
                @Override public void error(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
                @Override public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
            });
            Document doc = builder.parse(new ByteArrayInputStream(rawBytes));
            enforceMaxDepth(doc.getDocumentElement(), 1);
            return doc;
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("XML ONVIF inválido: " + e.getMessage(), e);
        }
    }

    private static void trySetFeature(DocumentBuilderFactory dbf, String feature, boolean value) {
        try {
            dbf.setFeature(feature, value);
        } catch (Exception ignored) {
            // Some Android Expat parsers do not expose every Apache Xerces feature;
            // pre-parse DOCTYPE/ENTITY rejection and depth checks remain enforced.
        }
    }

    private static void enforceMaxDepth(Node node, int depth) throws IOException {
        if (node == null) return;
        if (depth > MAX_XML_DEPTH) {
            throw new IOException("XML ONVIF excede profundidad máxima permitida (" + MAX_XML_DEPTH + ")");
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                enforceMaxDepth(child, depth + 1);
            }
        }
    }

    public static List<Element> findElementsByLocalName(Node root, String localName) {
        List<Element> out = new ArrayList<>();
        if (root == null || localName == null) return out;
        collectByLocalName(root, localName, out);
        return out;
    }

    private static void collectByLocalName(Node node, String localName, List<Element> out) {
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            Element el = (Element) node;
            String ln = el.getLocalName() != null ? el.getLocalName() : stripPrefix(el.getNodeName());
            if (localName.equalsIgnoreCase(ln)) {
                out.add(el);
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectByLocalName(children.item(i), localName, out);
        }
    }

    public static String findFirstText(Node root, String localName) {
        List<Element> list = findElementsByLocalName(root, localName);
        if (list.isEmpty()) return "";
        String t = list.get(0).getTextContent();
        return t != null ? t.trim() : "";
    }

    public static Element findFirstElement(Node root, String localName) {
        List<Element> list = findElementsByLocalName(root, localName);
        return list.isEmpty() ? null : list.get(0);
    }

    private static String stripPrefix(String name) {
        if (name == null) return "";
        int idx = name.indexOf(':');
        return idx >= 0 ? name.substring(idx + 1) : name;
    }

    public static String xmlEscape(String value) {
        if (value == null) return "";
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
