package com.example.warehouse_proj.warehouse;

import com.example.warehouse_proj.aisle.AisleRepository;
import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.employee.WarehouseEmployeeRepository;
import org.junit.jupiter.api.AfterEach;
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

/** Creating, reading, updating and deleting warehouses, over an in-memory repository: no database. */
class WarehouseServiceTests {

    private final InMemoryRepository<Warehouse, WarehouseRepository> warehouses =
            InMemoryRepository.of(WarehouseRepository.class);
    private final AisleRepository aisles = mock(AisleRepository.class);
    private final WarehouseEmployeeRepository employees = mock(WarehouseEmployeeRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final WarehouseService service = new WarehouseService(
            warehouses.repository(), aisles, audit, new PaginationService(), employees);

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Warehouse warehouse(String name) {
        return warehouses.add(new Warehouse(name));
    }

    private static WarehouseDtos.Request request(String name) {
        return new WarehouseDtos.Request(name);
    }

    private static List<String> names(List<WarehouseDtos.Response> responses) {
        return responses.stream().map(WarehouseDtos.Response::name).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheWarehouseWithATrimmedNameAndRecordsIt() {
            WarehouseDtos.Response created = service.create(request("  North Depot "));

            Warehouse stored = warehouses.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("North Depot", stored.getName());
            assertEquals("North Depot", created.name());
            assertTrue(created.active());
            verify(warehouses.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Warehouse", created.id());
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoWarehouses() {
            assertEquals(List.of(), service.list());
        }

        @Test
        void leavesOutDeletedWarehouses() {
            warehouse("North Depot");
            warehouse("South Depot");
            warehouse("Closed Depot").setActive(false);

            assertEquals(List.of("North Depot", "South Depot"), names(service.list()));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveWarehousesAndTheTotals() {
            warehouse("North Depot");
            warehouse("South Depot");
            warehouse("Closed Depot").setActive(false);
            warehouse("West Depot");

            PageResponse<WarehouseDtos.Response> page = service.page(new PageQuery(1, 2, "name", "asc", null));

            assertEquals(List.of("West Depot"), names(page.items()));
            assertEquals(3, page.totalItems());
            assertEquals(2, page.totalPages());
            assertTrue(page.last());
        }

        @Test
        void aPageCannotBeSortedByAFieldThatIsNotOffered() {
            assertRefused(HttpStatus.BAD_REQUEST, () -> service.page(new PageQuery(0, 10, "version", "asc", null)));
        }
    }

    @Nested
    class ReadOne {

        @Test
        void returnsTheWarehouse() {
            Warehouse north = warehouse("North Depot");

            WarehouseDtos.Response found = service.get(north.getId());

            assertEquals(north.getId(), found.id());
            assertEquals("North Depot", found.name());
        }

        @Test
        void anUnknownWarehouseIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Warehouse not found", e.getReason());
        }

        @Test
        void aDeletedWarehouseIsNotFound() {
            Warehouse closed = warehouse("Closed Depot");
            closed.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(closed.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesTheNameAndRecordsIt() {
            Warehouse north = warehouse("North Depot");

            WarehouseDtos.Response saved = service.update(north.getId(), request("  Northern Depot "));

            assertEquals("Northern Depot", north.getName());
            assertEquals("Northern Depot", saved.name());
            assertEquals(1, warehouses.rows().size());
            verify(warehouses.repository()).saveAndFlush(north);
            verify(audit).record(AuditAction.UPDATE, "Warehouse", north.getId());
        }

        @Test
        void anUnknownWarehouseIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(UUID.randomUUID(), request("Depot")));

            assertEquals(List.of(), warehouses.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedWarehouseIsNotFoundAndStaysAsItWas() {
            Warehouse closed = warehouse("Closed Depot");
            closed.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(closed.getId(), request("Depot")));

            assertEquals("Closed Depot", closed.getName());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Warehouse north = warehouse("North Depot");
            setVersion(north, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.update(north.getId(), request("Depot")));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("North Depot", north.getName());
            verify(warehouses.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheWarehouseAndRecordsIt() {
            Warehouse north = warehouse("North Depot");
            warehouse("South Depot");

            service.delete(north.getId());

            assertFalse(north.isActive());
            assertTrue(warehouses.rows().contains(north));
            assertEquals(List.of("South Depot"), names(service.list()));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(north.getId()));
            verify(warehouses.repository(), never()).delete(any(Warehouse.class));
            verify(warehouses.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Warehouse", north.getId());
        }

        @Test
        void isRefusedWhileItStillHasAisles() {
            Warehouse north = warehouse("North Depot");
            when(aisles.existsByWarehouseIdAndActiveTrue(north.getId())).thenReturn(true);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.delete(north.getId()));

            assertEquals("Warehouse still has aisles", e.getReason());
            assertTrue(north.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void isRefusedWhileItStillHasEmployees() {
            Warehouse north = warehouse("North Depot");
            when(employees.existsByWarehouseIdAndActiveTrue(north.getId())).thenReturn(true);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.delete(north.getId()));

            assertEquals("Warehouse still has employees", e.getReason());
            assertTrue(north.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void onlyTheAislesAndEmployeesOfThatWarehouseBlockIt() {
            Warehouse north = warehouse("North Depot");
            Warehouse south = warehouse("South Depot");
            when(aisles.existsByWarehouseIdAndActiveTrue(south.getId())).thenReturn(true);
            when(employees.existsByWarehouseIdAndActiveTrue(south.getId())).thenReturn(true);

            service.delete(north.getId());

            assertFalse(north.isActive());
            assertTrue(south.isActive());
        }

        @Test
        void anUnknownWarehouseIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aWarehouseCannotBeDeletedTwice() {
            Warehouse north = warehouse("North Depot");
            service.delete(north.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(north.getId()));

            verify(audit).record(AuditAction.DELETE, "Warehouse", north.getId()); // once, not twice
        }
    }

    @Nested
    class RequestValidation {

        @Test
        void acceptsAName() {
            assertEquals(Set.of(), invalidFields(request("North Depot")));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void requiresAName(String name) {
            assertEquals(Set.of("name"), invalidFields(request(name)));
        }

        @Test
        void limitsTheNameTo200Characters() {
            assertEquals(Set.of(), invalidFields(request("x".repeat(200))));
            assertEquals(Set.of("name"), invalidFields(request("x".repeat(201))));
        }
    }
}
