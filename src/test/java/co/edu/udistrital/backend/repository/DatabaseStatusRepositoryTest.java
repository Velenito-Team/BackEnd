package co.edu.udistrital.backend.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class DatabaseStatusRepositoryTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final DatabaseStatusRepository repository = new DatabaseStatusRepository(mongo);

    @Test
    void mapsReplicaSetAndPrimaryStatusFromHelloCommand() {
        when(mongo.executeCommand(new Document("hello", 1)))
                .thenReturn(new Document("setName", "rs0").append("isWritablePrimary", true));
        assertEquals(new DatabaseStatusRepository.Status("rs0", true), repository.current());
        verify(mongo).executeCommand(new Document("hello", 1));
        verifyNoMoreInteractions(mongo);
    }

    @Test
    void defaultsPrimaryToFalseWhenFieldIsAbsent() {
        when(mongo.executeCommand(new Document("hello", 1))).thenReturn(new Document("setName", "rs0"));
        assertEquals(new DatabaseStatusRepository.Status("rs0", false), repository.current());
    }
}
