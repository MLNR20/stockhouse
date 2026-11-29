package com.example.warehouse_proj.howsold;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.example.warehouse_proj.common.ServiceTestSupport.assertRefused;
import static com.example.warehouse_proj.common.ServiceTestSupport.clearRequest;
import static com.example.warehouse_proj.common.ServiceTestSupport.requestNamingVersion;
import static com.example.warehouse_proj.common.ServiceTestSupport.setVersion;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Creating, reading, updating and deleting units of measure, over in-memory repositories: no database. */
class HowSoldServiceTests {

    private final InMemoryRepository<HowSold, HowSoldRepository> units =
            InMemoryRepository.of(HowSoldRepository.class);
    private final InMemoryRepository<HowSoldConversion, HowSoldConversionRepository> conversions =
            InMemoryRepository.of(HowSoldConversionRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final HowSoldService service = new HowSoldService(
            units.repository(), conversions.repository(), audit, new PaginationService());

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private HowSold unit(String name, int level) {
        return units.add(new HowSold(name, level));
    }

    private HowSoldConversion conversion(HowSold from, HowSold to) {
        return conversions.add(new HowSoldConversion(from, to, BigDecimal.valueOf(12)));
    }

    private static HowSoldDtos.Request request(String name, int level) {
        return new HowSoldDtos.Request(name, level);
    }

    private static List<String> names(List<HowSoldDtos.Response> responses) {
        return responses.stream().map(HowSoldDtos.Response::name).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheUnitWithATrimmedNameAndRecordsIt() {
            HowSoldDtos.Response created = service.create(request("  Pallet  ", 1));

            HowSold stored = units.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("Pallet", stored.getName());
            assertEquals(1, stored.getLevel());
            assertEquals("Pallet", created.name());
            assertEquals(1, created.level());
            assertTrue(created.active());
            verify(units.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "HowSold", created.id());
        }

        @Test
        void allowsTwoUnitsOnTheSameLevel() {
            unit("Case", 3);

            service.create(request("Box", 3));

            assertEquals(2, units.activeRows().size());
        }

        @ParameterizedTest
        @ValueSource(strings = {"Case", "case", "CASE", "  Case  "})
        void refusesANameAnotherUnitHasIgnoringCaseAndSpaces(String name) {
            unit("Case", 3);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(name, 4)));

            assertEquals("A unit named \"" + name.trim() + "\" already exists", e.getReason());
            assertEquals(1, units.rows().size());
            verify(units.repository(), never()).save(any());
            verifyNoInteractions(audit);
        }

        @Test
        void canReuseTheNameOfADeletedUnit() {
            HowSold old = unit("Case", 3);
            old.setActive(false);

            HowSoldDtos.Response created = service.create(request("Case", 3));

            assertNotEquals(old.getId(), created.id());
            assertEquals(2, units.rows().size());
            assertEquals(1, units.activeRows().size());
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoUnits() {
            assertEquals(List.of(), service.list());
        }

        @Test
        void leavesOutDeletedUnits() {
            unit("Pallet", 1);
            unit("Crate", 2).setActive(false);
            unit("Each", 5);

            assertEquals(List.of("Pallet", "Each"), names(service.list()));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveUnitsAndTheTotals() {
            unit("Pallet", 1);
            unit("Crate", 2).setActive(false);
            unit("Case", 3);
            unit("Each", 5);

            PageResponse<HowSoldDtos.Response> page = service.page(new PageQuery(0, 2, "level", "asc", null));

            assertEquals(List.of("Pallet", "Case"), names(page.items()));
            assertEquals(0, page.page());
            assertEquals(2, page.size());
            assertEquals(3, page.totalItems());
            assertEquals(2, page.totalPages());
            assertTrue(page.first());
            assertFalse(page.last());
            // The database does the sorting, so check what it was asked for.
            ArgumentCaptor<Pageable> asked = ArgumentCaptor.forClass(Pageable.class);
            verify(units.repository()).findAllByActiveTrue(asked.capture());
            assertEquals(Sort.by("level").ascending().and(Sort.by("id").ascending()), asked.getValue().getSort());
        }

        @Test
        void aPageCannotBeSortedByAFieldThatIsNotOffered() {
            assertRefused(HttpStatus.BAD_REQUEST,
                    () -> service.page(new PageQuery(0, 10, "active", "asc", null)));
        }
    }

    @Nested
    class ReadOne {

        @Test
        void returnsTheUnit() {
            HowSold pallet = unit("Pallet", 1);

            HowSoldDtos.Response found = service.get(pallet.getId());

            assertEquals(pallet.getId(), found.id());
            assertEquals("Pallet", found.name());
            assertEquals(1, found.level());
            assertTrue(found.active());
        }

        @Test
        void anUnknownUnitIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Unit of measure not found", e.getReason());
        }

        @Test
        void aDeletedUnitIsNotFound() {
            HowSold pallet = unit("Pallet", 1);
            pallet.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(pallet.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesNameAndLevelAndRecordsIt() {
            HowSold box = unit("Box", 3);

            HowSoldDtos.Response saved = service.update(box.getId(), request("  Carton ", 4));

            assertEquals("Carton", box.getName());
            assertEquals(4, box.getLevel());
            assertEquals(box.getId(), saved.id());
            assertEquals("Carton", saved.name());
            assertEquals(4, saved.level());
            assertEquals(1, units.rows().size());
            verify(units.repository()).saveAndFlush(box);
            verify(audit).record(AuditAction.UPDATE, "HowSold", box.getId());
        }

        @Test
        void aUnitDoesNotClashWithItsOwnName() {
            HowSold box = unit("Box", 3);

            service.update(box.getId(), request("BOX", 3));

            assertEquals("BOX", box.getName());
        }

        @Test
        void refusesAnotherUnitsNameAndChangesNothing() {
            unit("Case", 3);
            HowSold box = unit("Box", 3);

            assertRefused(HttpStatus.CONFLICT, () -> service.update(box.getId(), request(" case ", 4)));

            assertEquals("Box", box.getName());
            assertEquals(3, box.getLevel());
            verify(units.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void canTakeTheNameOfADeletedUnit() {
            unit("Case", 3).setActive(false);
            HowSold box = unit("Box", 3);

            service.update(box.getId(), request("Case", 3));

            assertEquals("Case", box.getName());
        }

        @Test
        void anUnknownUnitIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(UUID.randomUUID(), request("Box", 3)));

            assertEquals(List.of(), units.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedUnitIsNotFoundAndStaysAsItWas() {
            HowSold box = unit("Box", 3);
            box.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(box.getId(), request("Carton", 4)));

            assertEquals("Box", box.getName());
            assertFalse(box.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            HowSold box = unit("Box", 3);
            setVersion(box, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(box.getId(), request("Carton", 4)));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("Box", box.getName());
            assertEquals(3, box.getLevel());
            verify(units.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"2", "\"2\""})
        void namingTheCurrentVersionOrNoneGoesThrough(String header) {
            HowSold box = unit("Box", 3);
            setVersion(box, 2);
            requestNamingVersion(header);

            service.update(box.getId(), request("Carton", 3));

            assertEquals("Carton", box.getName());
        }
    }

    /** A conversion must keep going from a higher unit (smaller number) down to a lower one. */
    @Nested
    class UpdateLevel {

        // Pallet (level 2) -> Case (level 3) -> Each (level 5)
        private final HowSold pallet = unit("Pallet", 2);
        private final HowSold crate = unit("Case", 3);
        private final HowSold each = unit("Each", 5);

        private void convertDownTheChain() {
            conversion(pallet, crate);
            conversion(crate, each);
        }

        @ParameterizedTest
        @ValueSource(ints = {1, 2})
        void cannotRiseToOrAboveTheUnitThatConvertsIntoIt(int level) {
            convertDownTheChain();

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(crate.getId(), request("Case", level)));

            assertEquals("Level " + level + " would break the conversion from Pallet to Case. "
                    + "Change or delete that conversion first.", e.getReason());
            assertEquals(3, crate.getLevel());
            verify(units.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void cannotDropToTheLevelOfTheUnitItConvertsInto() {
            convertDownTheChain();

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(crate.getId(), request("Case", 5)));

            assertEquals("Level 5 would break the conversion from Case to Each. "
                    + "Change or delete that conversion first.", e.getReason());
            assertEquals(3, crate.getLevel());
        }

        @Test
        void canMoveAnywhereBetweenTheTwo() {
            convertDownTheChain();

            assertEquals(4, service.update(crate.getId(), request("Case", 4)).level());
        }

        @Test
        void aDeletedConversionDoesNotHoldItBack() {
            conversion(pallet, crate).setActive(false);

            assertEquals(1, service.update(crate.getId(), request("Case", 1)).level());
        }

        @Test
        void aUnitWithNoConversionCanTakeAnyLevel() {
            conversion(crate, each);

            assertEquals(5, service.update(pallet.getId(), request("Pallet", 5)).level());
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheUnitAndRecordsIt() {
            HowSold box = unit("Box", 3);
            unit("Each", 5);

            service.delete(box.getId());

            assertFalse(box.isActive());
            assertTrue(units.rows().contains(box));
            assertEquals(List.of("Each"), names(service.list()));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(box.getId()));
            verify(units.repository(), never()).delete(box);
            verify(units.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "HowSold", box.getId());
        }

        @Test
        void freesTheNameForANewUnit() {
            HowSold box = unit("Box", 3);

            service.delete(box.getId());

            assertNotEquals(box.getId(), service.create(request("Box", 3)).id());
        }

        @Test
        void anUnknownUnitIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aUnitCannotBeDeletedTwice() {
            HowSold box = unit("Box", 3);
            service.delete(box.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(box.getId()));

            verify(audit).record(AuditAction.DELETE, "HowSold", box.getId()); // once, not twice
        }
    }
}
