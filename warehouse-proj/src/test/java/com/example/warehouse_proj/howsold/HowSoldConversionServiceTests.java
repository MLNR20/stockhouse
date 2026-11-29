package com.example.warehouse_proj.howsold;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Creating, reading, updating and deleting the conversions between units of measure, over in-memory repositories:
 * no database.
 */
class HowSoldConversionServiceTests {

    private final InMemoryRepository<HowSoldConversion, HowSoldConversionRepository> conversions =
            InMemoryRepository.of(HowSoldConversionRepository.class);
    private final InMemoryRepository<HowSold, HowSoldRepository> units =
            InMemoryRepository.of(HowSoldRepository.class);
    private final InMemoryRepository<Product, ProductRepository> products =
            InMemoryRepository.of(ProductRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final HowSoldConversionService service = new HowSoldConversionService(
            conversions.repository(), units.repository(), products.repository(), audit, new PaginationService());

    private final HowSold pallet = unit("Pallet", 2);
    private final HowSold crate = unit("Case", 3);
    private final HowSold each = unit("Each", 5);
    private final Product mouse = product("Mouse");

    /** The query that only this repository has, answered from the same stored rows. */
    @BeforeEach
    void answerEntitySpecificQueries() {
        when(conversions.repository().findAllByProductIdAndActiveTrue(any())).thenAnswer(call -> conversions
                .activeRows()
                .stream()
                .filter(c -> c.getProduct() != null && c.getProduct().getId().equals(call.getArgument(0)))
                .toList());
    }

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private HowSold unit(String name, int level) {
        return units.add(new HowSold(name, level));
    }

    private Product product(String name) {
        return products.add(new Product(name, BigDecimal.TEN));
    }

    /** A stored conversion; a null product means "all products". */
    private HowSoldConversion stored(HowSold from, HowSold to, Product product) {
        HowSoldConversion conversion = new HowSoldConversion(from, to, BigDecimal.valueOf(12));
        conversion.setProduct(product);
        return conversions.add(conversion);
    }

    private static HowSoldConversionDtos.Request request(HowSold from, HowSold to, int amount, Product product) {
        return new HowSoldConversionDtos.Request(
                from.getId(), to.getId(), BigDecimal.valueOf(amount), product == null ? null : product.getId());
    }

    private static List<UUID> ids(List<HowSoldConversionDtos.Response> responses) {
        return responses.stream().map(HowSoldConversionDtos.Response::id).toList();
    }

    @Nested
    class Create {

        @Test
        void savesAConversionForAllProductsAndRecordsIt() {
            HowSoldConversionDtos.Response created = service.create(request(crate, each, 12, null));

            HowSoldConversion saved = conversions.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals(crate, saved.getParentHowSold());
            assertEquals(each, saved.getChildHowSold());
            assertEquals(BigDecimal.valueOf(12), saved.getUnitConversion());
            assertNull(saved.getProduct());
            assertEquals("Case", created.parentHowSoldName());
            assertEquals("Each", created.childHowSoldName());
            assertNull(created.productId());
            assertTrue(created.productActive());
            assertTrue(created.active());
            verify(conversions.repository()).save(saved);
            verify(audit).record(AuditAction.CREATE, "HowSoldConversion", created.id());
        }

        @Test
        void savesAConversionForOneProduct() {
            HowSoldConversionDtos.Response created = service.create(request(crate, each, 24, mouse));

            assertEquals(mouse.getId(), created.productId());
            assertEquals("Mouse", created.productName());
        }

        @Test
        void refusesAUnitConvertedIntoItself() {
            var e = assertRefused(HttpStatus.BAD_REQUEST, () -> service.create(request(crate, crate, 1, null)));

            assertEquals("Parent and child how sold must be different", e.getReason());
            assertNothingSaved();
        }

        @Test
        void refusesAConversionUpTheLevels() {
            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(each, crate, 12, null)));

            assertTrue(e.getReason().contains("Each is level 5 and Case is level 3"), e.getReason());
            assertNothingSaved();
        }

        @Test
        void refusesAConversionBetweenUnitsOnTheSameLevel() {
            HowSold box = unit("Box", 3);

            assertRefused(HttpStatus.CONFLICT, () -> service.create(request(crate, box, 2, null)));

            assertNothingSaved();
        }

        @Test
        void refusesAnUnknownUnitOnEitherSide() {
            HowSold unknown = new HowSold("Drum", 4);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(unknown, each, 12, null)));
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(crate, unknown, 12, null)));

            assertEquals("How sold not found", e.getReason());
            assertNothingSaved();
        }

        @Test
        void refusesADeletedUnitOnEitherSide() {
            HowSold deleted = unit("Drum", 4);
            deleted.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(deleted, each, 12, null)));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(crate, deleted, 12, null)));

            assertNothingSaved();
        }

        @Test
        void refusesAnUnknownOrDeletedProduct() {
            Product deleted = product("Old Monitor");
            deleted.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.create(request(crate, each, 12, new Product("Ghost", BigDecimal.ONE))));
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.create(request(crate, each, 12, deleted)));

            assertEquals("Product not found", e.getReason());
            assertNothingSaved();
        }

        @Test
        void refusesASecondConversionForAllProductsFromTheSameUnit() {
            stored(pallet, crate, null);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(pallet, each, 480, null)));

            assertEquals("Pallet already has a conversion for all products. Edit that one instead.", e.getReason());
            assertEquals(1, conversions.rows().size());
        }

        @Test
        void refusesASecondConversionForTheSameProductFromTheSameUnit() {
            stored(crate, each, mouse);

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(crate, each, 24, mouse)));

            assertEquals("Case already has a conversion for Mouse. Edit that one instead.", e.getReason());
            assertEquals(1, conversions.rows().size());
        }

        @Test
        void allowsOneForAllProductsAndOneForEachProduct() {
            stored(crate, each, null);

            service.create(request(crate, each, 24, mouse));
            service.create(request(crate, each, 6, product("Desk")));

            assertEquals(3, conversions.activeRows().size());
        }

        @Test
        void allowsOneForEachLargerUnit() {
            stored(crate, each, null);

            service.create(request(pallet, crate, 40, null));

            assertEquals(2, conversions.activeRows().size());
        }

        @Test
        void canReplaceADeletedConversion() {
            stored(crate, each, null).setActive(false);

            service.create(request(crate, each, 24, null));

            assertEquals(1, conversions.activeRows().size());
        }

        private void assertNothingSaved() {
            assertEquals(List.of(), conversions.rows());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoConversions() {
            assertEquals(List.of(), service.list(null));
        }

        @Test
        void leavesOutDeletedConversions() {
            HowSoldConversion kept = stored(crate, each, null);
            stored(pallet, crate, null).setActive(false);

            assertEquals(List.of(kept.getId()), ids(service.list(null)));
        }

        @Test
        void canBeNarrowedToOneProduct() {
            stored(crate, each, null);
            HowSoldConversion ofMouse = stored(crate, each, mouse);
            stored(crate, each, product("Desk"));
            stored(pallet, crate, mouse).setActive(false);

            assertEquals(List.of(ofMouse.getId()), ids(service.list(mouse.getId())));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveConversionsAndTheTotals() {
            stored(crate, each, null);
            stored(crate, each, mouse).setActive(false);
            HowSoldConversion last = stored(pallet, crate, null);

            PageResponse<HowSoldConversionDtos.Response> page =
                    service.page(new PageQuery(1, 1, "unitConversion", "desc", null));

            assertEquals(List.of(last.getId()), ids(page.items()));
            assertEquals(2, page.totalItems());
            assertEquals(2, page.totalPages());
            assertTrue(page.last());
            // The database does the sorting, so check what it was asked for.
            ArgumentCaptor<Pageable> asked = ArgumentCaptor.forClass(Pageable.class);
            verify(conversions.repository()).findAllByActiveTrue(asked.capture());
            assertEquals(Sort.by("unitConversion").descending().and(Sort.by("id").ascending()),
                    asked.getValue().getSort());
        }

        @Test
        void aPageCannotBeSortedByAFieldThatIsNotOffered() {
            assertRefused(HttpStatus.BAD_REQUEST,
                    () -> service.page(new PageQuery(0, 10, "name", "asc", null)));
        }
    }

    @Nested
    class ReadOne {

        @Test
        void returnsTheConversionWithTheNamesItRefersTo() {
            HowSoldConversion conversion = stored(crate, each, mouse);

            HowSoldConversionDtos.Response found = service.get(conversion.getId());

            assertEquals(conversion.getId(), found.id());
            assertEquals(crate.getId(), found.parentHowSoldId());
            assertEquals(each.getId(), found.childHowSoldId());
            assertEquals("Case", found.parentHowSoldName());
            assertEquals("Each", found.childHowSoldName());
            assertEquals(BigDecimal.valueOf(12), found.unitConversion());
            assertEquals("Mouse", found.productName());
        }

        @Test
        void showsWhichOfThemWereDeleted() {
            HowSoldConversion conversion = stored(crate, each, mouse);
            crate.setActive(false);
            mouse.setActive(false);

            HowSoldConversionDtos.Response found = service.get(conversion.getId());

            assertFalse(found.parentHowSoldActive());
            assertTrue(found.childHowSoldActive());
            assertFalse(found.productActive());
        }

        @Test
        void anUnknownConversionIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Conversion not found", e.getReason());
        }

        @Test
        void aDeletedConversionIsNotFound() {
            HowSoldConversion conversion = stored(crate, each, null);
            conversion.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(conversion.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesUnitsAmountAndProductAndRecordsIt() {
            HowSoldConversion conversion = stored(crate, each, null);

            HowSoldConversionDtos.Response saved =
                    service.update(conversion.getId(), request(pallet, crate, 40, mouse));

            assertEquals(pallet, conversion.getParentHowSold());
            assertEquals(crate, conversion.getChildHowSold());
            assertEquals(BigDecimal.valueOf(40), conversion.getUnitConversion());
            assertEquals(mouse, conversion.getProduct());
            assertEquals(conversion.getId(), saved.id());
            assertEquals("Pallet", saved.parentHowSoldName());
            assertEquals(1, conversions.rows().size());
            verify(conversions.repository()).saveAndFlush(conversion);
            verify(audit).record(AuditAction.UPDATE, "HowSoldConversion", conversion.getId());
        }

        @Test
        void aConversionDoesNotClashWithItself() {
            HowSoldConversion conversion = stored(crate, each, null);

            service.update(conversion.getId(), request(crate, each, 24, null));

            assertEquals(BigDecimal.valueOf(24), conversion.getUnitConversion());
        }

        @Test
        void canBecomeAConversionForAllProducts() {
            HowSoldConversion conversion = stored(crate, each, mouse);

            service.update(conversion.getId(), request(crate, each, 12, null));

            assertNull(conversion.getProduct());
        }

        @Test
        void canKeepAProductThatWasSinceDeleted() {
            HowSoldConversion conversion = stored(crate, each, mouse);
            mouse.setActive(false);

            HowSoldConversionDtos.Response saved =
                    service.update(conversion.getId(), request(crate, each, 24, mouse));

            assertEquals(mouse.getId(), saved.productId());
            assertFalse(saved.productActive());
        }

        @Test
        void cannotTakeThePlaceOfAnotherConversion() {
            stored(pallet, crate, null);
            HowSoldConversion conversion = stored(crate, each, null);

            assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(conversion.getId(), request(pallet, each, 480, null)));

            assertUnchanged(conversion);
        }

        @Test
        void refusesAUnitConvertedIntoItself() {
            HowSoldConversion conversion = stored(crate, each, null);

            assertRefused(HttpStatus.BAD_REQUEST,
                    () -> service.update(conversion.getId(), request(crate, crate, 1, null)));

            assertUnchanged(conversion);
        }

        @Test
        void refusesAConversionUpTheLevels() {
            HowSoldConversion conversion = stored(crate, each, null);

            assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(conversion.getId(), request(each, crate, 12, null)));

            assertUnchanged(conversion);
        }

        @Test
        void cannotSwitchToADeletedUnit() {
            HowSoldConversion conversion = stored(crate, each, null);
            HowSold deleted = unit("Drum", 1);
            deleted.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(conversion.getId(), request(deleted, each, 12, null)));

            assertUnchanged(conversion);
        }

        @Test
        void cannotSwitchToADeletedProduct() {
            HowSoldConversion conversion = stored(crate, each, null);
            mouse.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(conversion.getId(), request(crate, each, 12, mouse)));

            assertUnchanged(conversion);
        }

        @Test
        void anUnknownConversionIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(UUID.randomUUID(), request(crate, each, 12, null)));

            assertEquals(List.of(), conversions.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedConversionIsNotFound() {
            HowSoldConversion conversion = stored(crate, each, null);
            conversion.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(conversion.getId(), request(crate, each, 24, null)));

            assertUnchanged(conversion);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            HowSoldConversion conversion = stored(crate, each, null);
            setVersion(conversion, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(conversion.getId(), request(crate, each, 24, null)));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertUnchanged(conversion);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"2", "\"2\""})
        void namingTheCurrentVersionOrNoneGoesThrough(String header) {
            HowSoldConversion conversion = stored(crate, each, null);
            setVersion(conversion, 2);
            requestNamingVersion(header);

            service.update(conversion.getId(), request(crate, each, 24, null));

            assertEquals(BigDecimal.valueOf(24), conversion.getUnitConversion());
        }

        /** Still "1 Case = 12 Each for all products", with nothing saved or recorded. */
        private void assertUnchanged(HowSoldConversion conversion) {
            assertEquals(crate, conversion.getParentHowSold());
            assertEquals(each, conversion.getChildHowSold());
            assertEquals(BigDecimal.valueOf(12), conversion.getUnitConversion());
            assertNull(conversion.getProduct());
            verify(conversions.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheConversionAndRecordsIt() {
            HowSoldConversion conversion = stored(crate, each, null);

            service.delete(conversion.getId());

            assertFalse(conversion.isActive());
            assertTrue(conversions.rows().contains(conversion));
            assertEquals(List.of(), service.list(null));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(conversion.getId()));
            assertTrue(crate.isActive());
            assertTrue(each.isActive());
            verify(conversions.repository(), never()).delete(conversion);
            verify(conversions.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "HowSoldConversion", conversion.getId());
        }

        @Test
        void anUnknownConversionIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aConversionCannotBeDeletedTwice() {
            HowSoldConversion conversion = stored(crate, each, null);
            service.delete(conversion.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(conversion.getId()));

            verify(audit).record(AuditAction.DELETE, "HowSoldConversion", conversion.getId()); // once, not twice
        }
    }
}
