package com.example.warehouse_proj.truck;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.shipment.ShipmentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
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

/** Creating, reading, updating and deleting trucks, over an in-memory repository: no database. */
class TruckServiceTests {

    private final InMemoryRepository<Truck, TruckRepository> trucks = InMemoryRepository.of(TruckRepository.class);
    private final ShipmentRepository shipments = mock(ShipmentRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final TruckService service =
            new TruckService(trucks.repository(), shipments, audit, new PaginationService());

    /** The plate queries only the truck repository has, answered from the same stored rows. */
    @BeforeEach
    void answerEntitySpecificQueries() {
        when(trucks.repository().existsByPlateNumberIgnoreCaseAndActiveTrue(any())).thenAnswer(call ->
                trucks.activeRows().stream().anyMatch(t -> t.getPlateNumber().equalsIgnoreCase(call.getArgument(0))));
        when(trucks.repository().existsByPlateNumberIgnoreCaseAndActiveTrueAndIdNot(any(), any())).thenAnswer(call ->
                trucks.activeRows().stream().anyMatch(t -> t.getPlateNumber().equalsIgnoreCase(call.getArgument(0))
                        && !t.getId().equals(call.getArgument(1))));
    }

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Truck truck(String plate) {
        return trucks.add(new Truck(plate, "Volvo FH", new BigDecimal("12000.00"), TruckStatus.AVAILABLE));
    }

    private static TruckDtos.Request request(String plate, String model, String capacity, TruckStatus status) {
        return new TruckDtos.Request(plate, model, capacity == null ? null : new BigDecimal(capacity), status);
    }

    private static TruckDtos.Request request(String plate) {
        return request(plate, "Scania R450", "9000.50", null);
    }

    private static List<String> plates(List<TruckDtos.Response> responses) {
        return responses.stream().map(TruckDtos.Response::plateNumber).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheTruckWithTrimmedTextAndRecordsIt() {
            TruckDtos.Response created =
                    service.create(request("  ABC-123 ", " Scania R450 ", "9000.50", TruckStatus.MAINTENANCE));

            Truck stored = trucks.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("ABC-123", stored.getPlateNumber());
            assertEquals("Scania R450", stored.getModel());
            assertEquals(new BigDecimal("9000.50"), stored.getCapacityKg());
            assertEquals(TruckStatus.MAINTENANCE, stored.getStatus());
            assertEquals("ABC-123", created.plateNumber());
            assertEquals(TruckStatus.MAINTENANCE, created.status());
            assertTrue(created.active());
            verify(trucks.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Truck", created.id());
        }

        @Test
        void withoutAStatusStartsAsAvailable() {
            TruckDtos.Response created = service.create(request("ABC-123"));

            assertEquals(TruckStatus.AVAILABLE, created.status());
        }

        @ParameterizedTest
        @ValueSource(strings = {"ABC-123", "abc-123", "  Abc-123 "})
        void aPlateAnActiveTruckHasIsRefusedIgnoringCaseAndSpaces(String plate) {
            truck("ABC-123");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(plate)));

            assertEquals("A truck with this plate number already exists", e.getReason());
            assertEquals(1, trucks.rows().size());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedTrucksPlateCanBeUsedAgain() {
            truck("ABC-123").setActive(false);

            service.create(request("ABC-123"));

            assertEquals(2, trucks.rows().size());
            assertEquals(1, trucks.activeRows().size());
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoTrucks() {
            assertEquals(List.of(), service.list());
        }

        @Test
        void leavesOutDeletedTrucks() {
            truck("AAA-111");
            truck("BBB-222");
            truck("OLD-000").setActive(false);

            assertEquals(List.of("AAA-111", "BBB-222"), plates(service.list()));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveTrucksAndTheTotals() {
            truck("AAA-111");
            truck("BBB-222");
            truck("OLD-000").setActive(false);
            truck("CCC-333");

            PageResponse<TruckDtos.Response> page = service.page(new PageQuery(1, 2, "plateNumber", "asc", null));

            assertEquals(List.of("CCC-333"), plates(page.items()));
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
        void returnsTheTruck() {
            Truck volvo = truck("AAA-111");

            TruckDtos.Response found = service.get(volvo.getId());

            assertEquals(volvo.getId(), found.id());
            assertEquals("AAA-111", found.plateNumber());
            assertEquals("Volvo FH", found.model());
            assertEquals(new BigDecimal("12000.00"), found.capacityKg());
            assertEquals(TruckStatus.AVAILABLE, found.status());
        }

        @Test
        void anUnknownTruckIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Truck not found", e.getReason());
        }

        @Test
        void aDeletedTruckIsNotFound() {
            Truck old = truck("OLD-000");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(old.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesEveryFieldTrimmedAndRecordsIt() {
            Truck volvo = truck("AAA-111");

            TruckDtos.Response saved =
                    service.update(volvo.getId(), request(" ZZZ-999 ", " Scania R450 ", "9000.50", TruckStatus.IN_TRANSIT));

            assertEquals("ZZZ-999", volvo.getPlateNumber());
            assertEquals("Scania R450", volvo.getModel());
            assertEquals(new BigDecimal("9000.50"), volvo.getCapacityKg());
            assertEquals(TruckStatus.IN_TRANSIT, volvo.getStatus());
            assertEquals("ZZZ-999", saved.plateNumber());
            assertEquals(1, trucks.rows().size());
            verify(trucks.repository()).saveAndFlush(volvo);
            verify(audit).record(AuditAction.UPDATE, "Truck", volvo.getId());
        }

        @ParameterizedTest
        @EnumSource(TruckStatus.class)
        void withoutAStatusKeepsTheOneItHad(TruckStatus before) {
            Truck volvo = truck("AAA-111");
            volvo.setStatus(before);

            service.update(volvo.getId(), request("AAA-111"));

            assertEquals(before, volvo.getStatus());
        }

        @Test
        void canKeepItsOwnPlateOrOnlyChangeItsCase() {
            Truck volvo = truck("AAA-111");

            service.update(volvo.getId(), request("aaa-111"));

            assertEquals("aaa-111", volvo.getPlateNumber());
        }

        @Test
        void cannotTakeThePlateOfAnotherActiveTruck() {
            Truck volvo = truck("AAA-111");
            truck("BBB-222");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.update(volvo.getId(), request("bbb-222")));

            assertEquals("A truck with this plate number already exists", e.getReason());
            assertEquals("AAA-111", volvo.getPlateNumber());
            verify(trucks.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void canTakeThePlateOfADeletedTruck() {
            Truck volvo = truck("AAA-111");
            truck("BBB-222").setActive(false);

            service.update(volvo.getId(), request("BBB-222"));

            assertEquals("BBB-222", volvo.getPlateNumber());
        }

        @Test
        void anUnknownTruckIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(UUID.randomUUID(), request("AAA-111")));

            assertEquals(List.of(), trucks.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedTruckIsNotFoundAndStaysAsItWas() {
            Truck old = truck("OLD-000");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(old.getId(), request("AAA-111")));

            assertEquals("OLD-000", old.getPlateNumber());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Truck volvo = truck("AAA-111");
            setVersion(volvo, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.update(volvo.getId(), request("ZZZ-999")));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("AAA-111", volvo.getPlateNumber());
            verify(trucks.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheTruckAndRecordsIt() {
            Truck volvo = truck("AAA-111");
            truck("BBB-222");

            service.delete(volvo.getId());

            assertFalse(volvo.isActive());
            assertTrue(trucks.rows().contains(volvo));
            assertEquals(List.of("BBB-222"), plates(service.list()));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(volvo.getId()));
            verify(trucks.repository(), never()).delete(any(Truck.class));
            verify(trucks.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Truck", volvo.getId());
        }

        @Test
        void isRefusedWhileItStillHasShipments() {
            Truck volvo = truck("AAA-111");
            when(shipments.existsByTruckIdAndActiveTrue(volvo.getId())).thenReturn(true);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.delete(volvo.getId()));

            assertEquals("Truck still has shipments", e.getReason());
            assertTrue(volvo.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void onlyTheShipmentsOfThatTruckBlockIt() {
            Truck first = truck("AAA-111");
            Truck second = truck("BBB-222");
            when(shipments.existsByTruckIdAndActiveTrue(second.getId())).thenReturn(true);

            service.delete(first.getId());

            assertFalse(first.isActive());
            assertTrue(second.isActive());
        }

        @Test
        void anUnknownTruckIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aTruckCannotBeDeletedTwice() {
            Truck volvo = truck("AAA-111");
            service.delete(volvo.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(volvo.getId()));

            verify(audit).record(AuditAction.DELETE, "Truck", volvo.getId()); // once, not twice
        }
    }

    @Nested
    class RequestValidation {

        @Test
        void acceptsACompleteRequestWithOrWithoutAStatus() {
            assertEquals(Set.of(), invalidFields(request("ABC-123", "Scania", "9000.50", null)));
            assertEquals(Set.of(), invalidFields(request("ABC-123", "Scania", "9000.50", TruckStatus.IN_TRANSIT)));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void requiresAPlateAndAModel(String blank) {
            assertEquals(Set.of("plateNumber", "model"), invalidFields(request(blank, blank, "1.00", null)));
        }

        @Test
        void limitsThePlateTo20AndTheModelTo100Characters() {
            assertEquals(Set.of(), invalidFields(request("x".repeat(20), "y".repeat(100), "1.00", null)));
            assertEquals(Set.of("plateNumber", "model"),
                    invalidFields(request("x".repeat(21), "y".repeat(101), "1.00", null)));
        }

        @Test
        void requiresACapacity() {
            assertEquals(Set.of("capacityKg"), invalidFields(request("ABC-123", "Scania", null, null)));
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "0.00", "0.009", "-5"})
        void theCapacityMustBeAtLeastOneHundredthOfAKilogram(String capacity) {
            assertEquals(Set.of("capacityKg"), invalidFields(request("ABC-123", "Scania", capacity, null)));
        }

        @ParameterizedTest
        @ValueSource(strings = {"0.01", "99999999.99"})
        void acceptsUpToEightWholeDigitsAndTwoDecimals(String capacity) {
            assertEquals(Set.of(), invalidFields(request("ABC-123", "Scania", capacity, null)));
        }

        @ParameterizedTest
        @ValueSource(strings = {"100000000", "1.005"})
        void refusesMoreWholeDigitsOrDecimalsThanThat(String capacity) {
            assertEquals(Set.of("capacityKg"), invalidFields(request("ABC-123", "Scania", capacity, null)));
        }
    }
}
