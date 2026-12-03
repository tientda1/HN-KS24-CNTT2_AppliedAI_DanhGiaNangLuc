package vn.rikkei.libra.ai;

import java.util.List;

public record AiRecommendationResponse(String query, List<Item> items, String model) {

    public record Item(Long bookId, String title, String author, String reason) {
    }
}
