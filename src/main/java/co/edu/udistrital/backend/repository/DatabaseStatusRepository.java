package co.edu.udistrital.backend.repository;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DatabaseStatusRepository {
    private final MongoTemplate mongo;

    public DatabaseStatusRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public record Status(String replicaSet, boolean primary) { }

    public Status current() {
        var hello = mongo.executeCommand(new Document("hello", 1));
        return new Status(hello.getString("setName"), hello.getBoolean("isWritablePrimary", false));
    }
}
