package edu.ieu.se302.examscheduler.controller;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * The Help screen: shows the help document (help/help.txt) with a list of topics on the left and the text
 * of the chosen topic on the right.
 *
 * <p>It opens in its own window with {@link #open(Window)}, so the user can read the help next to the screen
 * they are working on. A Help button of the main window can open it with this method.
 */
public class HelpController {

    /** The help document. A line that starts with "# " starts a new topic. */
    public static final String HELP_FILE = "/edu/ieu/se302/examscheduler/help/help.txt";
    public static final String FXML_FILE = "/edu/ieu/se302/examscheduler/view/help.fxml";

    /** One topic of the help document. */
    public record HelpTopic(String title, String text) {
        @Override
        public String toString() {
            return title; // shown in the list of topics
        }
    }

    private static Stage window; // the open help window, so it is not opened twice

    @FXML private ListView<HelpTopic> topicList;
    @FXML private Label topicTitle;
    @FXML private Label topicText;
    @FXML private ScrollPane textPane;

    @FXML
    public void initialize() {
        topicList.getItems().setAll(loadTopics());
        topicList.getSelectionModel().selectedItemProperty().addListener((obs, old, topic) -> showTopic(topic));
        topicList.getSelectionModel().selectFirst();
    }

    private void showTopic(HelpTopic topic) {
        topicTitle.setText(topic == null ? "" : topic.title());
        topicText.setText(topic == null ? "" : topic.text());
        textPane.setVvalue(0);
    }

    /** Opens the help window, or brings it to the front if it is already open. */
    public static void open(Window owner) {
        if (window != null) {
            window.show();
            window.toFront();
            return;
        }
        try {
            Parent root = new FXMLLoader(HelpController.class.getResource(FXML_FILE)).load();
            window = new Stage();
            window.setTitle("Exam Scheduler - Help");
            window.setScene(new Scene(root, 820, 560));
            if (owner != null) {
                window.initOwner(owner);
            }
            window.setOnHidden(e -> window = null);
            window.show();
        } catch (IOException e) {
            window = null;
            System.out.println("Could not open the help window: " + e.getMessage());
        }
    }

    /** Reads the topics of the help document. */
    public static List<HelpTopic> loadTopics() {
        InputStream in = HelpController.class.getResourceAsStream(HELP_FILE);
        if (in == null) {
            throw new IllegalStateException("The help document is missing: " + HELP_FILE);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return parseTopics(reader.lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the help document", e);
        }
    }

    /**
     * Splits the lines of the help document into topics. A line "# Title" starts a topic; the lines after it,
     * up to the next title, are its text. Lines before the first title are ignored.
     */
    public static List<HelpTopic> parseTopics(List<String> lines) {
        List<HelpTopic> topics = new ArrayList<>();
        String title = null;
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith("# ")) {
                if (title != null) {
                    topics.add(new HelpTopic(title, text.toString().strip()));
                }
                title = line.substring(2).strip();
                text.setLength(0);
            } else if (title != null) {
                text.append(line).append('\n');
            }
        }
        if (title != null) {
            topics.add(new HelpTopic(title, text.toString().strip()));
        }
        return topics;
    }
}
