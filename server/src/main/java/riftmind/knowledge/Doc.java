package riftmind.knowledge;

public record Doc(String id, String kind, String hero, String other, String title, String text) {
    public String content() { return title + " " + text; }
}
