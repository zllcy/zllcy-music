package com.zllcy.music.ui.components;

import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.beans.property.StringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;

public final class SearchField extends HBox {

    private final TextField textField = new TextField();
    private final Button clearButton;

    public SearchField(String prompt) {
        getStyleClass().add("search-field");
        setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        setSpacing(7);
        setMinHeight(36);
        setPrefHeight(36);
        setMaxWidth(268);

        textField.setPromptText(prompt);
        textField.getStyleClass().add("search-input");
        textField.setMinWidth(0);
        textField.setPrefWidth(200);
        HBox.setHgrow(textField, javafx.scene.layout.Priority.ALWAYS);

        clearButton = new Button();
        clearButton.setGraphic(Icons.view(Icons.Glyph.CLOSE, 12));
        clearButton.getStyleClass().addAll("search-clear", "icon-button");
        clearButton.setFocusTraversable(false);
        clearButton.setMinSize(20, 20);
        clearButton.setPrefSize(20, 20);
        clearButton.setMaxSize(20, 20);
        clearButton.setOnAction(e -> {
            textField.clear();
            textField.requestFocus();
        });
        clearButton.visibleProperty().bind(textField.textProperty().isNotEmpty());
        clearButton.managedProperty().bind(clearButton.visibleProperty());

        getChildren().addAll(Icons.view(Icons.Glyph.SEARCH, 15, "search-icon"), textField, clearButton);

        textField.focusedProperty().addListener((obs, oldValue, newValue) -> {
            if (newValue) {
                if (!getStyleClass().contains("focused")) {
                    getStyleClass().add("focused");
                }
            } else {
                getStyleClass().remove("focused");
            }
        });
        textField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (!textField.getText().isEmpty()) {
                    textField.clear();
                } else {
                    textField.getParent().requestFocus();
                }
                event.consume();
            }
        });
        UiUtils.installTooltip(textField, "搜索歌曲、歌手或专辑");
    }

    public StringProperty textProperty() {
        return textField.textProperty();
    }

    public String getText() {
        return textField.getText();
    }

    public void focusSearch() {
        textField.requestFocus();
        textField.selectAll();
    }

    public TextField textField() {
        return textField;
    }
}
