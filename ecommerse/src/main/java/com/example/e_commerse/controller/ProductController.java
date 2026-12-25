package com.example.e_commerse.controller;

import com.example.e_commerse.service.ProductsService;
import com.example.e_commerse.entity.ProductResponse;
import com.example.e_commerse.entity.Products;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@CrossOrigin(origins = "http://localhost:5173", allowCredentials = "true")
@RequestMapping("/api/products")
public class ProductController {
    @Autowired
    ProductsService productsService;
    
    @PostMapping("/post")
    public Products postproduct(@RequestBody Products products){
        return productsService.save(products);
    }

    @GetMapping
    public java.util.List<Products> getProducts() {
        return productsService.getProducts();
    }
    @GetMapping("/{name}/{id}")
    public Optional<ProductResponse> getproducts(@PathVariable String name, @PathVariable String id){
      return productsService.get(name,id);
    }
    @GetMapping("/{name}")
    public List<ProductResponse> getall(@PathVariable String name){
       return productsService.getall(name);
    }
    @GetMapping("/search")
    public Page<Products> search_products(
            @RequestParam String name,
            @RequestParam (defaultValue = "0") int page,
            @RequestParam (defaultValue = "20") int size
    ){
      return  productsService.search_prodcut_pagining(name,page,size);
    }
}
