package edu.ieu.se302.examscheduler.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.ieu.se302.examscheduler.controller.HelpController.HelpTopic;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HelpControllerTest {

    @Test
    void helpFilesExist() {
        assertNotNull(HelpController.class.getResource(HelpController.HELP_FILE));
        assertNotNull(HelpController.class.getResource(HelpController.FXML_FILE));
    }

    @Test
    void titleLinesStartNewTopics() {
        List<HelpTopic> topics = HelpController.parseTopics(List.of(
                "text before the first title is ignored",
                "# First",
                "line 1",
                "",
                "line 2",
                "# Second",
                "only line"));
        assertEquals(2, topics.size());
        assertEquals(new HelpTopic("First", "line 1\n\nline 2"), topics.get(0));
        assertEquals(new HelpTopic("Second", "only line"), topics.get(1));
    }

    @Test
    void helpDocumentCoversEveryScreen() {
        List<String> titles = new ArrayList<>();
        for (HelpTopic topic : HelpController.loadTopics()) {
            titles.add(topic.title());
            assertFalse(topic.text().isBlank(), topic.title() + " has no text");
        }
        assertEquals("Getting started", titles.get(0));
        assertTrue(titles.containsAll(List.of("Importing the input files", "Input file formats", "Import errors",
                "Exam period", "Generating the schedule", "When the data changes", "Settings",
                "Exporting and printing")), titles.toString());
    }
}
