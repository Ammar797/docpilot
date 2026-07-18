package com.docpilot.scanner.service;

import com.docpilot.common.model.ProjectMetadata;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class PomParserService {

    public ProjectMetadata parse(Path pomXml) {
        try {
            Document doc = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder()
                    .parse(pomXml.toFile());
            doc.getDocumentElement().normalize();

            String artifactId = directChildText(doc.getDocumentElement(), "artifactId");
            String version = directChildText(doc.getDocumentElement(), "version");

            List<String> deps = new ArrayList<>();
            NodeList artifactIds = doc.getElementsByTagName("artifactId");
            for (int i = 0; i < artifactIds.getLength(); i++) {
                deps.add(artifactIds.item(i).getTextContent().trim());
            }

            String framework = deps.contains("spring-boot-starter-web") ? "spring-boot" : "unknown";

            return ProjectMetadata.builder()
                    .projectName(artifactId)
                    .version(version)
                    .framework(framework)
                    .dependencies(deps)
                    .buildTool("maven")
                    .build();

        } catch (Exception e) {
            log.warn("Could not parse pom.xml at {}: {}", pomXml, e.getMessage());
            return ProjectMetadata.builder().buildTool("maven").build();
        }
    }

    private String directChildText(Element parent, String tagName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals(tagName)) {
                return node.getTextContent().trim();
            }
        }
        return "";
    }
}
