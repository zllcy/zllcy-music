package com.zllcy.music;

import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * 应用版本号的唯一读取入口。
 * 构建时 Maven / Gradle 会把 {@code pom.xml} 中的 project.version 写入 version.properties。
 */
public final class AppVersion {

    private static final String VERSION_FILE = "/com/zllcy/music/version.properties";
    private static final String VERSION = load();

    private AppVersion() {
    }

    public static String get() {
        return VERSION;
    }

    private static String load() {
        String version = readVersionFile();
        if (version != null) {
            return version;
        }
        // IDEA 直接运行不会执行 Maven 资源过滤，此时从项目根目录的 pom.xml 读取。
        version = readPomVersion();
        return version != null ? version : "dev";
    }

    private static String readVersionFile() {
        Properties properties = new Properties();
        try (InputStream input = AppVersion.class.getResourceAsStream(VERSION_FILE)) {
            if (input == null) {
                return null;
            }
            properties.load(input);
            String version = properties.getProperty("app.version", "").trim();
            // 未经 Maven 构建时占位符不会被替换。
            if (!version.isEmpty() && !version.contains("${")) {
                return version;
            }
        } catch (IOException error) {
            System.err.println("Cannot read application version: " + error.getMessage());
        }
        return null;
    }

    private static String readPomVersion() {
        Path pom = Paths.get("pom.xml");
        if (!Files.isRegularFile(pom)) {
            return null;
        }
        try (InputStream input = Files.newInputStream(pom)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
                factory.setXIncludeAware(false);
                factory.setExpandEntityReferences(false);
            } catch (Exception ignored) {
                // 平台解析器不支持部分安全特性时继续读取版本资源。
            }
            Document document = factory.newDocumentBuilder().parse(input);
            NodeList children = document.getDocumentElement().getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (node.getNodeType() == Node.ELEMENT_NODE && "version".equals(node.getNodeName())) {
                    String version = node.getTextContent().trim();
                    if (!version.isEmpty()) {
                        return version;
                    }
                }
            }
        } catch (Exception error) {
            System.err.println("Cannot read pom.xml version: " + error.getMessage());
        }
        return null;
    }
}
