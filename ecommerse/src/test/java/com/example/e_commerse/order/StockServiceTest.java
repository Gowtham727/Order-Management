package com.example.e_commerse.order;

import com.example.e_commerse.entity.Products;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.mongodb.core.query.UpdateDefinition;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockServiceTest {

    @Mock
    MongoTemplate mongoTemplate;

    private StockService service;

    @BeforeEach
    void setUp() {
        service = new StockService(mongoTemplate);
    }

    private void databaseModifies(long modified) {
        when(mongoTemplate.updateFirst(any(Query.class), any(UpdateDefinition.class), eq(Products.class)))
                .thenReturn(UpdateResult.acknowledged(modified, modified, null));
    }

    @Test
    void tryReserve_returnsTrueWhenTheConditionalUpdateModifiedARow() {
        databaseModifies(1);

        assertTrue(service.tryReserve("p1", 2));
    }

    @Test
    void tryReserve_returnsFalseWhenNothingMatched_notEnoughStockOrUnknownProduct() {
        databaseModifies(0);

        assertFalse(service.tryReserve("p1", 2));
    }

    @Test
    void tryReserve_checksStockAndDecrementsInTheSameUpdate() {
        databaseModifies(1);

        service.tryReserve("p1", 2);

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(query.capture(), update.capture(), eq(Products.class));

        Document stockCondition = (Document) query.getValue().getQueryObject().get("stock");
        assertEquals(2, stockCondition.get("$gte"));
        Document inc = (Document) update.getValue().getUpdateObject().get("$inc");
        assertEquals(-2, inc.get("stock"));
    }

    @Test
    void release_addsTheUnitsBack() {
        databaseModifies(1);

        service.release("p1", 3);

        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(any(Query.class), update.capture(), eq(Products.class));
        Document inc = (Document) update.getValue().getUpdateObject().get("$inc");
        assertEquals(3, inc.get("stock"));
    }

    @Test
    void rejectsNonPositiveQuantities() {
        assertThrows(IllegalArgumentException.class, () -> service.tryReserve("p1", 0));
        assertThrows(IllegalArgumentException.class, () -> service.tryReserve("p1", -1));
        assertThrows(IllegalArgumentException.class, () -> service.release("p1", 0));
    }
}
