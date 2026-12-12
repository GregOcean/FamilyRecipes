package com.familyrecipes.entity;

import lombok.Data;
import java.time.LocalDateTime;

/**
 * 菜谱关联的外部饭店/外卖链接（区别于做法链接，仅创建者本人、好友及同群成员可见，不随公开菜谱展示）
 */
@Data
public class RestaurantLink {
    private Long id;
    private Long recipeId;
    private String title;
    private String url;
    private String source;
    private String notes;
    private Integer sortOrder;
    private Long addedBy;
    private LocalDateTime createdAt;
}
