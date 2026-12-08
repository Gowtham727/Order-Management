package com.example.e_commerse.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Optional;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProductResponse {
    private Products products;
    private String response_time;
    private String source;


}
