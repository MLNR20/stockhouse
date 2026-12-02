package com.example.warehouse_proj.aisle;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.shelf.ShelfRepository;
import com.example.warehouse_proj.warehouse.Warehouse;
import com.example.warehouse_proj.warehouse.WarehouseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.example.warehouse_proj.common.ServiceTestSupport.assertRefused;
import static com.example.warehouse_proj.common.ServiceTestSupport.clearRequest;
import static com.example.warehouse_proj.common.ServiceTestSupport.invalidFields;
import static com.example.warehouse_proj.common.ServiceTestSupport.requestNamingVersion;
import static com.example.warehouse_proj.common.ServiceTestSupport.setVersion;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Creating, reading, updating and deleting aisles, over in-memory repositories: no database. */
class AisleServiceTests {

    private final InMemoryRepository<Aisle, AisleRepository> aisles = InMemoryRepository.of(AisleRepository.class);
    private final InMemoryRepository<Warehouse, WarehouseRepository> warehouses =
            InMemoryRepository.of(WarehouseRepository.class);
    private final ShelfRepository shelves = mock(ShelfRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final AisleService service = new AisleService(
            aisles.repository(), warehouses.repository(), shelves, audit, new PaginationService());

    /** The query only the aisle repository has, answered from the same stored rows. */
    @BeforeEach
    void answerEntitySpecificQueries() {
        when(aisles.repository().findAllByWarehouseIdAndActiveTrue(any())).thenAnswer(call -> aisles.activeRows()
                .stream()
                .filter(a -> a.getWarehouse().getId().equals(call.getArgument(0)))
                .toList());
    }

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Warehouse warehouse(String name) {
        return warehouses.add(new Warehouse(name));
    }

    private Aisle aisle(Warehouse warehouse, String name) {
        return aisles.add(new Aisle(warehouse, name));
    }

    private static AisleDtos.Request request(UUID warehouseId, String name) {
        return new AisleDtos.Request(warehouseId, name);
    }

    private static List<String> names(List<AisleDtos.Response> responses) {
        return responses.stream().map(AisleDtos.Response::name).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheAisleInItsWarehouseWithATrimmedNameAndRecordsIt() {
            Warehouse north = warehouse("North Depot");

            AisleDtos.Response created = service.create(request(north.getId(), "  A1 "));

            Aisle stored = aisles.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("A1", stored.getName());
            assertEquals(north, stored.getWarehouse());
            assertEquals("A1", created.name());
            assertEquals(north.getId(), created.warehouseId());
            assertTrue(created.active());
            verify(aisles.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Aisle", created.id());
        }

        @Test
        void inAnUnknownWarehouseIsRefusedAndSavesNothing() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(UUID.randomUUID(), "A1")));

            assertEquals("Warehouse not found", e.getReason());
            assertEquals(List.of(), aisles.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void inADeletedWarehouseIsRefusedAndSavesNothing() {
            Warehouse closed = warehouse("Closed Depot");
            closed.setActive(false);

            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(closed.getId(), "A1")));

            assertEquals("Warehouse not found", e.getReason());
            assertEquals(List.of(), aisles.rows());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoAisles() {
            assertEquals(List.of(), service.list(null));
        }

        @Test
        void leavesOutDeletedAisles() {
            Warehouse north = warehouse("North Depot");
            aisle(north, "A1");
            aisle(north, "A2");
            aisle(north, "Old").setActive(false);

            assertEquals(List.of("A1", "A2"), names(service.list(null)));
        }

        @Test
        void canBeNarrowedToOneWarehouse() {
            Warehouse north = warehouse("North Depot");
            Warehouse south = warehouse("South Depot");
            aisle(north, "A1");
            aisle(south, "B1");
            aisle(north, "Old").setActive(false);

            assertEquals(List.of("A1"), names(service.list(north.getId())));
            assertEquals(List.of("B1"), names(service.list(south.getId())));
            assertEquals(List.of(), names(service.list(UUID.randomUUID())));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveAislesAndTheTotals() {
            Warehouse north = warehouse("North Depot");
            aisle(north, "A1");
            aisle(north, "A2");
            aisle(north, "Old").setActive(false);
            aisle(north, "A3");

            PageResponse<AisleDtos.Response> page = service.page(new PageQuery(1, 2, "name", "asc", null));

            assertEquals(List.of("A3"), names(page.items()));
            assertEquals(3, page.totalItems());
            assertEquals(2, page.totalPages());
            assertTrue(page.last());
        }

        @Test
        void aPageCannotBeSortedByAFieldThatIsNotOffered() {
            assertRefused(HttpStatus.BAD_REQUEST, () -> service.page(new PageQuery(0, 10, "warehouse", "asc", null)));
        }
    }

    @Nested
    class ReadOne {

        @Test
        void returnsTheAisle() {
            Warehouse north = warehouse("North Depot");
            Aisle a1 = aisle(north, "A1");

            AisleDtos.Response found = service.get(a1.getId());

            assertEquals(a1.getId(), found.id());
            assertEquals("A1", found.name());
            assertEquals(north.getId(), found.warehouseId());
        }

        @Test
        void anUnknownAisleIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Aisle not found", e.getReason());
        }

        @Test
        void aDeletedAisleIsNotFound() {
            Aisle old = aisle(warehouse("North Depot"), "Old");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(old.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesNameAndWarehouseAndRecordsIt() {
            Warehouse north = warehouse("North Depot");
            Warehouse south = warehouse("South Depot");
            Aisle a1 = aisle(north, "A1");

            AisleDtos.Response saved = service.update(a1.getId(), request(south.getId(), "  B7 "));

            assertEquals("B7", a1.getName());
            assertEquals(south, a1.getWarehouse());
            assertEquals("B7", saved.name());
            assertEquals(south.getId(), saved.warehouseId());
            assertEquals(1, aisles.rows().size());
            verify(aisles.repository()).saveAndFlush(a1);
            verify(audit).record(AuditAction.UPDATE, "Aisle", a1.getId());
        }

        @Test
        void cannotMoveToAnUnknownWarehouse() {
            Warehouse north = warehouse("North Depot");
            Aisle a1 = aisle(north, "A1");

            var e = assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(a1.getId(), request(UUID.randomUUID(), "B7")));

            assertEquals("Warehouse not found", e.getReason());
            assertEquals(north, a1.getWarehouse());
            assertEquals("A1", a1.getName());
            verify(aisles.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void cannotMoveToADeletedWarehouse() {
            Warehouse north = warehouse("North Depot");
            Warehouse closed = warehouse("Closed Depot");
            closed.setActive(false);
            Aisle a1 = aisle(north, "A1");

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(a1.getId(), request(closed.getId(), "B7")));

            assertEquals(north, a1.getWarehouse());
            verifyNoInteractions(audit);
        }

        @Test
        void anUnknownAisleIsNotFound() {
            Warehouse north = warehouse("North Depot");

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(UUID.randomUUID(), request(north.getId(), "A1")));

            assertEquals(List.of(), aisles.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedAisleIsNotFoundAndStaysAsItWas() {
            Warehouse north = warehouse("North Depot");
            Aisle old = aisle(north, "Old");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(old.getId(), request(north.getId(), "A1")));

            assertEquals("Old", old.getName());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Warehouse north = warehouse("North Depot");
            Aisle a1 = aisle(north, "A1");
            setVersion(a1, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(a1.getId(), request(north.getId(), "B7")));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("A1", a1.getName());
            verify(aisles.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheAisleAndRecordsIt() {
            Warehouse north = warehouse("North Depot");
            Aisle a1 = aisle(north, "A1");
            aisle(north, "A2");

            service.delete(a1.getId());

            assertFalse(a1.isActive());
            assertTrue(north.isActive());
            assertTrue(aisles.rows().contains(a1));
            assertEquals(List.of("A2"), names(service.list(null)));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(a1.getId()));
            verify(aisles.repository(), never()).delete(any(Aisle.class));
            verify(aisles.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Aisle", a1.getId());
        }

        @Test
        void isRefusedWhileItStillHasShelves() {
            Aisle a1 = aisle(warehouse("North Depot"), "A1");
            when(shelves.existsByAisleIdAndActiveTrue(a1.getId())).thenReturn(true);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.delete(a1.getId()));

            assertEquals("Aisle still has shelves", e.getReason());
            assertTrue(a1.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void onlyTheShelvesOfThatAisleBlockIt() {
            Warehouse north = warehouse("North Depot");
            Aisle a1 = aisle(north, "A1");
            Aisle a2 = aisle(north, "A2");
            when(shelves.existsByAisleIdAndActiveTrue(a2.getId())).thenReturn(true);

            service.delete(a1.getId());

            assertFalse(a1.isActive());
            assertTrue(a2.isActive());
        }

        @Test
        void anUnknownAisleIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void anAisleCannotBeDeletedTwice() {
            Aisle a1 = aisle(warehouse("North Depot"), "A1");
            service.delete(a1.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(a1.getId()));

            verify(audit).record(AuditAction.DELETE, "Aisle", a1.getId()); // once, not twice
        }
    }

    @Nested
    class RequestValidation {

        @Test
        void acceptsAWarehouseAndAName() {
            assertEquals(Set.of(), invalidFields(request(UUID.randomUUID(), "A1")));
        }

        @Test
        void requiresAWarehouse() {
            assertEquals(Set.of("warehouseId"), invalidFields(request(null, "A1")));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void requiresAName(String name) {
            assertEquals(Set.of("name"), invalidFields(request(UUID.randomUUID(), name)));
        }

        @Test
        void limitsTheNameTo100Characters() {
            assertEquals(Set.of(), invalidFields(request(UUID.randomUUID(), "x".repeat(100))));
            assertEquals(Set.of("name"), invalidFields(request(UUID.randomUUID(), "x".repeat(101))));
        }
    }
}
