package com.example.e_commerse.order;

import com.example.e_commerse.entity.Products;
import com.mongodb.client.result.UpdateResult;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * The only place that changes product stock.
 *
 * Overselling is prevented by doing the check and the decrement in ONE atomic MongoDB update:
 *     update products set stock = stock - qty where _id = ? and stock >= qty
 * A single-document update is atomic in MongoDB, so two buyers racing for the last unit cannot
 * both match: one update modifies the document, the other matches nothing and fails cleanly.
 * No replica set, transaction or application-level lock is needed for this.
 */
@Service
public class StockService {

    private final MongoTemplate mongoTemplate;

    public StockService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** @return true if the units were reserved, false if there was not enough stock (or no such product). */
    public boolean tryReserve(String productId, int quantity) {
        requirePositive(quantity);
        Query query = Query.query(Criteria.where("id").is(productId).and("stock").gte(quantity));
        Update update = new Update().inc("stock", -quantity);
        UpdateResult result = mongoTemplate.updateFirst(query, update, Products.class);
        return result.getModifiedCount() == 1;
    }

    /** Gives reserved units back (payment failed, order cancelled, or a later step failed). */
    public void release(String productId, int quantity) {
        requirePositive(quantity);
        Query query = Query.query(Criteria.where("id").is(productId));
        Update update = new Update().inc("stock", quantity);
        mongoTemplate.updateFirst(query, update, Products.class);
    }

    private void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
