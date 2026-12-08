package com.example.e_commerse.service;

import com.example.e_commerse.entity.ProductResponse;
import com.example.e_commerse.entity.Products;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.repository.ProductRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductsServiceTest {

    @Mock
    ProductRepo productRepo;
    @Mock
    RedisTemplate<String, Object> redisTemplate;
    @Mock
    ValueOperations<String, Object> valueOps;
    @Mock
    StringRedisTemplate stringRedisTemplate;
    @Mock
    ValueOperations<String, String> stringOps;

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private ProductsService service;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(stringRedisTemplate.opsForValue()).thenReturn(stringOps);
        service = new ProductsService(productRepo, redisTemplate, stringRedisTemplate, mapper);
    }

    private Products mug() {
        return new Products("p1", "Mug", 12.0, "", 5);
    }

    // ---------------------------------------------------------------- save

    @Test
    void save_persistsAndBumpsCacheVersion() {
        Products input = mug();
        when(productRepo.save(input)).thenReturn(input);

        Products saved = service.save(input);

        assertSame(input, saved);
        verify(stringOps).increment("products:cache-version");
    }

    @Test
    void save_rejectsInvalidProductsWithoutTouchingDatabaseOrCache() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.save(new Products(null, " ", 1.0, "", 1))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.save(new Products(null, "Mug", -1.0, "", 1))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.save(new Products(null, "Mug", 1.0, "", -1))).getStatus());

        verify(productRepo, never()).save(any(Products.class));
        verify(stringOps, never()).increment(any(String.class));
    }

    // -------------------------------------------------------------- getall

    @Test
    void getall_cacheMiss_readsDatabase_andCachesForFiveMinutes() {
        List<Products> fromDb = List.of(mug());
        when(productRepo.findallbyname("Mug")).thenReturn(fromDb);

        List<ProductResponse> result = service.getall("Mug");

        assertEquals(1, result.size());
        assertEquals("DB", result.get(0).getSource());
        verify(valueOps).set(eq("search:v0:mug"), eq(fromDb), eq(Duration.ofMinutes(5)));
    }

    @Test
    void getall_cacheHit_skipsDatabase() {
        when(stringOps.get("products:cache-version")).thenReturn("3");
        Object cachedRow = mapper.convertValue(mug(), Map.class);
        when(valueOps.get("search:v3:wireless-headphones")).thenReturn(List.of(cachedRow));

        List<ProductResponse> result = service.getall("Wireless Headphones");

        assertEquals(1, result.size());
        assertEquals("CACHE", result.get(0).getSource());
        assertEquals("Mug", result.get(0).getProducts().getProduct_name());
        verify(productRepo, never()).findallbyname(any(String.class));
    }

    @Test
    void getall_newCacheVersionMakesOldEntriesUnreachable() {
        when(stringOps.get("products:cache-version")).thenReturn("4");
        when(valueOps.get("search:v3:mug")).thenReturn(List.of(mapper.convertValue(mug(), Map.class)));
        when(productRepo.findallbyname("Mug")).thenReturn(List.of(mug()));

        List<ProductResponse> result = service.getall("Mug");

        assertEquals("DB", result.get(0).getSource());
        verify(productRepo).findallbyname("Mug");
    }

    // ----------------------------------------------------------------- get

    @Test
    void get_cacheMiss_returnsDatabaseRow_andCachesIt() {
        Products product = mug();
        when(productRepo.findbyProduct("Mug")).thenReturn(Optional.of(product));

        Optional<ProductResponse> result = service.get("Mug", "p1");

        assertTrue(result.isPresent());
        assertEquals("DB", result.get().getSource());
        verify(valueOps).set(eq("product:v0:p1:mug"), eq(product), eq(Duration.ofMinutes(5)));
    }

    @Test
    void get_cacheHit_skipsDatabase() {
        when(valueOps.get("product:v0:p1:mug")).thenReturn(mapper.convertValue(mug(), Map.class));

        Optional<ProductResponse> result = service.get("Mug", "p1");

        assertEquals("CACHE", result.orElseThrow().getSource());
        verify(productRepo, never()).findbyProduct(any(String.class));
    }

    @Test
    void get_unknownProduct_isEmpty_andNothingIsCached() {
        when(productRepo.findbyProduct("Nothing")).thenReturn(Optional.empty());

        assertTrue(service.get("Nothing", "x").isEmpty());
        verify(valueOps, never()).set(any(String.class), any(), any(Duration.class));
    }

    // ---------------------------------------------------------- pagination

    @Test
    void searchPage_cacheMiss_cachesAPlainDtoNotThePageObject() {
        PageRequest pageable = PageRequest.of(0, 2);
        Page<Products> page = new PageImpl<>(List.of(mug()), pageable, 5);
        when(productRepo.find_by_name("Mug", pageable)).thenReturn(page);

        Page<Products> result = service.search_prodcut_pagining("Mug", 0, 2);

        assertSame(page, result);
        ArgumentCaptor<Object> cached = ArgumentCaptor.forClass(Object.class);
        verify(valueOps).set(eq("searchpage:v0:mug:page0:size2"), cached.capture(), eq(Duration.ofMinutes(5)));
        ProductsService.CachedPage dto = assertInstanceOf(ProductsService.CachedPage.class, cached.getValue());
        assertEquals(5, dto.total());
        assertEquals(1, dto.content().size());
    }

    @Test
    void searchPage_cacheHit_rebuildsPageWithTotal() {
        Object cachedValue = mapper.convertValue(
                new ProductsService.CachedPage(List.of(mug()), 5), Map.class);
        when(valueOps.get("searchpage:v0:mug:page0:size2")).thenReturn(cachedValue);

        Page<Products> result = service.search_prodcut_pagining("Mug", 0, 2);

        assertEquals(5, result.getTotalElements());
        assertEquals(1, result.getContent().size());
        assertEquals("Mug", result.getContent().get(0).getProduct_name());
        verify(productRepo, never()).find_by_name(any(String.class), any(PageRequest.class));
    }
}
