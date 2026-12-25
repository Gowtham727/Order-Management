package com.example.e_commerse.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Document(collection = "products")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Products {
    @Id

    private String id;
    private String product_name;
    private double price;
    private String imageUrl;

    // Units available. Only changed through StockService (atomic conditional update).
    private int stock;

}
