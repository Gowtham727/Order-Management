package com.example.e_commerse.service;

import com.example.e_commerse.entity.ProductResponse;
import com.example.e_commerse.entity.Products;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.repository.ProductRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Product catalog with a Redis cache-aside layer.
 *
 * Invalidation: every cache key contains a version number stored in Redis
 * ("products:cache-version"). Saving a product bumps the version, so every older key becomes
 * unreachable at once (O(1), no KEYS/SCAN) and expires on its own after the 5-minute TTL.
 *
 * Stock shown from the cache can be up to 5 minutes old. Checkout never relies on it: the order
 * flow reserves stock with an atomic database update (see StockService).
 */
@Service
public class ProductsService {

    static final String VERSION_KEY = "products:cache-version";
    static final Duration CACHE_TTL = Duration.ofMinutes(5);

    /** What we keep in Redis for a paginated search: the rows plus the total count. */
    public record CachedPage(List<Products> content, long total) {
    }

    private final ProductRepo productRepo;
    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    public ProductsService(ProductRepo productRepo,
                           RedisTemplate<String, Object> redisTemplate,
                           StringRedisTemplate stringRedisTemplate,
                           ObjectMapper objectMapper) {
        this.productRepo = productRepo;
        this.redisTemplate = redisTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
        this.objectMapper = objectMapper;
    }

    public Products save(Products products) {
        if (products.getProduct_name() == null || products.getProduct_name().isBlank()) {
            throw ApiException.badRequest("Product name is required");
        }
        if (products.getPrice() < 0) {
            throw ApiException.badRequest("Price cannot be negative");
        }
        if (products.getStock() < 0) {
            throw ApiException.badRequest("Stock cannot be negative");
        }
        Products saved = productRepo.save(products);
        invalidateCaches();
        return saved;
    }

    public List<Products> getProducts() {
        return productRepo.findAll();
    }

    public Optional<ProductResponse> get(String name, String id) {
        long start = System.nanoTime();
        String cacheKey = "product:v" + cacheVersion() + ":" + id + ":" + name.toLowerCase(Locale.ROOT);

        Object cachedValue = redisTemplate.opsForValue().get(cacheKey);
        if (cachedValue != null) {
            Products products = objectMapper.convertValue(cachedValue, Products.class);
            return Optional.of(new ProductResponse(products, elapsedMs(start), "CACHE"));
        }

        Optional<Products> found = productRepo.findbyProduct(name);
        String elapsed = elapsedMs(start);
        if (found.isPresent()) {
            Products db = found.get();
            redisTemplate.opsForValue().set(cacheKey, db, CACHE_TTL);
            return Optional.of(new ProductResponse(db, elapsed, "DB"));
        }
        return Optional.empty();
    }

    public List<ProductResponse> getall(String name) {
        long start = System.nanoTime();
        String cacheKey = "search:v" + cacheVersion() + ":" + name.toLowerCase(Locale.ROOT).replace(" ", "-");

        Object cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            String elapsed = elapsedMs(start);
            List<Products> productsList = objectMapper.convertValue(cached, new TypeReference<List<Products>>() {});
            return productsList.stream()
                    .map(p -> new ProductResponse(p, elapsed, "CACHE"))
                    .toList();
        }

        List<Products> productsList = productRepo.findallbyname(name);
        String elapsed = elapsedMs(start);
        redisTemplate.opsForValue().set(cacheKey, productsList, CACHE_TTL);
        return productsList.stream()
                .map(p -> new ProductResponse(p, elapsed, "DB"))
                .toList();
    }

    public Page<Products> search_prodcut_pagining(String name, int page, int size) {
        String cacheKey = "searchpage:v" + cacheVersion() + ":" + name.toLowerCase(Locale.ROOT)
                + ":page" + page + ":size" + size;

        Object cached = redisTemplate.opsForValue().get(cacheKey);
        Pageable pageable = PageRequest.of(page, size);
        if (cached != null) {
            CachedPage cachedPage = objectMapper.convertValue(cached, CachedPage.class);
            return new PageImpl<>(cachedPage.content(), pageable, cachedPage.total());
        }

        Page<Products> result = productRepo.find_by_name(name, pageable);
        // Cache a plain DTO: a Spring Data Page cannot be read back from JSON.
        redisTemplate.opsForValue().set(
                cacheKey,
                new CachedPage(result.getContent(), result.getTotalElements()),
                CACHE_TTL);
        return result;
    }

    // ---------- cache helpers ----------

    private void invalidateCaches() {
        stringRedisTemplate.opsForValue().increment(VERSION_KEY);
    }

    private String cacheVersion() {
        String version = stringRedisTemplate.opsForValue().get(VERSION_KEY);
        return version == null ? "0" : version;
    }

    private String elapsedMs(long startNanos) {
        double ms = (System.nanoTime() - startNanos) / 1_000_000.0;
        return String.format(Locale.ROOT, "%.2f", ms);
    }
}
