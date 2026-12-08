package com.example.e_commerse.repository;

import com.example.e_commerse.entity.Products;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public interface ProductRepo extends MongoRepository<Products,String> {
    @Query("{'product_name': ?0}")
    Optional<Products> findbyProduct(String name);

    @Query("{'product_name': ?0}")
    List<Products> findallbyname(String name);

    // The entity field is product_name, not name, so the derived query "find_by_name" had no
    // matching property. An explicit @Query makes the intent clear and works with paging.
    @Query("{'product_name': ?0}")
    Page<Products> find_by_name(String name, Pageable pageable);
}
