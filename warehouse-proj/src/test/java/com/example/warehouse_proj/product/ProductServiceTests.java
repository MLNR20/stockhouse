package com.example.warehouse_proj.product;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.category.Category;
import com.example.warehouse_proj.category.CategoryRepository;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.reorder.Reorder;
import com.example.warehouse_proj.reorder.ReorderRepository;
import com.example.warehouse_proj.reorder.ReorderStatus;
import com.example.warehouse_proj.supplier.Supplier;
import com.example.warehouse_proj.supplier.SupplierProduct;
import com.example.warehouse_proj.supplier.SupplierProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Collection;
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

/** Creating, reading, updating and deleting products, over in-memory repositories: no database. */
class ProductServiceTests {

    private final InMemoryRepository<Product, ProductRepository> products =
            InMemoryRepository.of(ProductRepository.class);
    private final InMemoryRepository<Category, CategoryRepository> categories =
            InMemoryRepository.of(CategoryRepository.class);
    private final InMemoryRepository<SupplierProduct, SupplierProductRepository> links =
            InMemoryRepository.of(SupplierProductRepository.class);
    private final InMemoryRepository<Reorder, ReorderRepository> reorders =
            InMemoryRepository.of(ReorderRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final ProductService service = new ProductService(products.repository(), categories.repository(),
            links.repository(), audit, new PaginationService(), reorders.repository());

    /** The queries that only one repository has, answered from the same stored rows. */
    @BeforeEach
    void answerEntitySpecificQueries() {
        when(products.repository().findAllByCategoryIdAndActiveTrue(any())).thenAnswer(call -> products.activeRows()
                .stream()
                .filter(p -> p.getCategory() != null && p.getCategory().getId().equals(call.getArgument(0)))
                .toList());
        when(links.repository().findAllByProductIdAndActiveTrue(any())).thenAnswer(call -> links.activeRows()
                .stream()
                .filter(link -> link.getProduct().getId().equals(call.getArgument(0)))
                .toList());
        when(links.repository().findAllByProductIdInAndActiveTrue(any())).thenAnswer(call -> {
            Collection<UUID> ids = call.getArgument(0);
            return links.activeRows().stream().filter(link -> ids.contains(link.getProduct().getId())).toList();
        });
        when(reorders.repository().existsByProductIdAndActiveTrueAndStatusIn(any(), any())).thenAnswer(call -> {
            Collection<ReorderStatus> statuses = call.getArgument(1);
            return reorders.activeRows().stream().anyMatch(r ->
                    r.getProduct().getId().equals(call.getArgument(0)) && statuses.contains(r.getStatus()));
        });
    }

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Product product(String name) {
        return products.add(new Product(name, new BigDecimal("10.00")));
    }

    private Category category(String name) {
        return categories.add(new Category(name, null));
    }

    private Category deletedCategory(String name) {
        Category category = category(name);
        category.setActive(false);
        return category;
    }

    private SupplierProduct link(Product product, String supplierName) {
        return links.add(new SupplierProduct(new Supplier(supplierName, "555", "sales@example.com"), product));
    }

    private static ProductDtos.Request request(String name, String price, UUID categoryId) {
        return new ProductDtos.Request(name, new BigDecimal(price), categoryId);
    }

    private static List<String> names(List<ProductDtos.Response> responses) {
        return responses.stream().map(ProductDtos.Response::name).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheProductWithATrimmedNameAndRecordsIt() {
            Category electronics = category("Electronics");

            ProductDtos.Response created =
                    service.create(request("  Wireless Mouse  ", "19.99", electronics.getId()));

            Product stored = products.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("Wireless Mouse", stored.getName());
            assertEquals(new BigDecimal("19.99"), stored.getBasePrice());
            assertEquals(electronics, stored.getCategory());
            assertEquals("Wireless Mouse", created.name());
            assertEquals(electronics.getId(), created.categoryId());
            assertEquals("Electronics", created.categoryName());
            assertTrue(created.active());
            assertEquals(List.of(), created.suppliers());
            verify(products.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Product", created.id());
        }

        @Test
        void withoutACategoryLeavesItUncategorised() {
            ProductDtos.Response created = service.create(request("Wireless Mouse", "19.99", null));

            assertNull(created.categoryId());
            assertNull(created.categoryName());
            assertTrue(created.categoryActive());
            assertEquals(1, products.rows().size());
        }

        @Test
        void inAnUnknownCategoryIsRefusedAndSavesNothing() {
            var e = assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.create(request("Wireless Mouse", "19.99", UUID.randomUUID())));

            assertEquals("Category not found", e.getReason());
            assertEquals(List.of(), products.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void inADeletedCategoryIsRefusedAndSavesNothing() {
            UUID deleted = deletedCategory("Electronics").getId();

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.create(request("Wireless Mouse", "19.99", deleted)));

            assertEquals("That category has been deleted", e.getReason());
            assertEquals(List.of(), products.rows());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoProducts() {
            assertEquals(List.of(), service.list(null));
        }

        @Test
        void leavesOutDeletedProducts() {
            product("Mouse");
            product("Keyboard");
            product("Old Monitor").setActive(false);

            assertEquals(List.of("Mouse", "Keyboard"), names(service.list(null)));
        }

        @Test
        void canBeNarrowedToOneCategory() {
            Category electronics = category("Electronics");
            product("Mouse").setCategory(electronics);
            product("Desk").setCategory(category("Furniture"));
            product("Tape");
            Product deleted = product("Old Monitor");
            deleted.setCategory(electronics);
            deleted.setActive(false);

            assertEquals(List.of("Mouse"), names(service.list(electronics.getId())));
        }

        @Test
        void namesEachProductsSuppliersInOrderWithoutRemovedLinks() {
            Product mouse = product("Mouse");
            Product desk = product("Desk");
            link(mouse, "Zenith");
            SupplierProduct deletedSupplier = link(mouse, "acme");
            deletedSupplier.getSupplier().setActive(false);
            link(mouse, "Removed Co").setActive(false);
            link(desk, "Woodworks");

            List<ProductDtos.Response> listed = service.list(null);

            ProductDtos.Response first = listed.getFirst();
            assertEquals(List.of("acme", "Zenith"), // ignoring case
                    first.suppliers().stream().map(ProductDtos.SupplierRef::name).toList());
            assertEquals(first.suppliers().stream().map(ProductDtos.SupplierRef::id).toList(), first.supplierIds());
            assertFalse(first.suppliers().getFirst().active()); // a deleted supplier is still named
            assertEquals(List.of("Woodworks"),
                    listed.get(1).suppliers().stream().map(ProductDtos.SupplierRef::name).toList());
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveProductsAndTheTotals() {
            product("Mouse");
            product("Keyboard");
            product("Old Monitor").setActive(false);
            Product desk = product("Desk");
            link(desk, "Woodworks");

            PageResponse<ProductDtos.Response> page =
                    service.page(new PageQuery(1, 2, "basePrice", "asc", null));

            assertEquals(List.of("Desk"), names(page.items()));
            assertEquals("Woodworks", page.items().getFirst().suppliers().getFirst().name());
            assertEquals(1, page.page());
            assertEquals(2, page.size());
            assertEquals(3, page.totalItems());
            assertEquals(2, page.totalPages());
            assertFalse(page.first());
            assertTrue(page.last());
            // The database does the sorting, so check what it was asked for.
            ArgumentCaptor<Pageable> asked = ArgumentCaptor.forClass(Pageable.class);
            verify(products.repository()).findAllByActiveTrue(asked.capture());
            assertEquals(Sort.by("basePrice").ascending().and(Sort.by("id").ascending()),
                    asked.getValue().getSort());
        }

        @Test
        void aPageCannotBeSortedByAFieldThatIsNotOffered() {
            assertRefused(HttpStatus.BAD_REQUEST,
                    () -> service.page(new PageQuery(0, 10, "category", "asc", null)));
        }
    }

    @Nested
    class ReadOne {

        @Test
        void returnsTheProductWithItsCategoryAndSuppliers() {
            Product mouse = product("Mouse");
            mouse.setCategory(category("Electronics"));
            SupplierProduct link = link(mouse, "Acme");

            ProductDtos.Response found = service.get(mouse.getId());

            assertEquals(mouse.getId(), found.id());
            assertEquals("Mouse", found.name());
            assertEquals(new BigDecimal("10.00"), found.basePrice());
            assertEquals("Electronics", found.categoryName());
            assertEquals(List.of(link.getSupplier().getId()), found.supplierIds());
        }

        @Test
        void showsThatItsCategoryWasDeleted() {
            Product mouse = product("Mouse");
            mouse.setCategory(deletedCategory("Electronics"));

            ProductDtos.Response found = service.get(mouse.getId());

            assertEquals("Electronics", found.categoryName());
            assertFalse(found.categoryActive());
        }

        @Test
        void anUnknownProductIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Product not found", e.getReason());
        }

        @Test
        void aDeletedProductIsNotFound() {
            Product mouse = product("Mouse");
            mouse.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(mouse.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesNamePriceAndCategoryAndRecordsIt() {
            Product mouse = product("Mouse");
            mouse.setCategory(category("Electronics"));
            Category accessories = category("Accessories");

            ProductDtos.Response saved = service.update(mouse.getId(),
                    request("  Silent Mouse ", "24.50", accessories.getId()));

            assertEquals("Silent Mouse", mouse.getName());
            assertEquals(new BigDecimal("24.50"), mouse.getBasePrice());
            assertEquals(accessories, mouse.getCategory());
            assertEquals(mouse.getId(), saved.id());
            assertEquals("Silent Mouse", saved.name());
            assertEquals("Accessories", saved.categoryName());
            assertEquals(1, products.rows().size());
            verify(products.repository()).saveAndFlush(mouse);
            verify(audit).record(AuditAction.UPDATE, "Product", mouse.getId());
        }

        @Test
        void keepsItsSuppliers() {
            Product mouse = product("Mouse");
            link(mouse, "Acme");

            ProductDtos.Response saved = service.update(mouse.getId(), request("Mouse", "11.00", null));

            assertEquals(List.of("Acme"), saved.suppliers().stream().map(ProductDtos.SupplierRef::name).toList());
        }

        @Test
        void withoutACategoryRemovesTheOneItHad() {
            Product mouse = product("Mouse");
            mouse.setCategory(category("Electronics"));

            ProductDtos.Response saved = service.update(mouse.getId(), request("Mouse", "10.00", null));

            assertNull(mouse.getCategory());
            assertNull(saved.categoryId());
        }

        @Test
        void canKeepACategoryThatWasSinceDeleted() {
            Product mouse = product("Mouse");
            Category deleted = deletedCategory("Electronics");
            mouse.setCategory(deleted);

            ProductDtos.Response saved =
                    service.update(mouse.getId(), request("Silent Mouse", "10.00", deleted.getId()));

            assertEquals("Silent Mouse", saved.name());
            assertEquals(deleted.getId(), saved.categoryId());
            assertFalse(saved.categoryActive());
        }

        // The service changes the name and price before it looks up the category, and relies on the transaction
        // rolling back. So these two check that nothing was saved or recorded, not the object in memory.

        @Test
        void cannotMoveToADeletedCategory() {
            Product mouse = product("Mouse");
            UUID deleted = deletedCategory("Electronics").getId();

            assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(mouse.getId(), request("Mouse", "10.00", deleted)));

            assertNull(mouse.getCategory());
            verify(products.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void cannotMoveToAnUnknownCategory() {
            Product mouse = product("Mouse");

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(mouse.getId(), request("Mouse", "10.00", UUID.randomUUID())));

            verify(products.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void anUnknownProductIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(UUID.randomUUID(), request("Mouse", "10.00", null)));

            assertEquals(List.of(), products.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedProductIsNotFoundAndStaysAsItWas() {
            Product mouse = product("Mouse");
            mouse.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND,
                    () -> service.update(mouse.getId(), request("Silent Mouse", "1.00", null)));

            assertEquals("Mouse", mouse.getName());
            assertFalse(mouse.isActive());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Product mouse = product("Mouse");
            setVersion(mouse, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(mouse.getId(), request("Silent Mouse", "1.00", null)));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("Mouse", mouse.getName());
            assertEquals(new BigDecimal("10.00"), mouse.getBasePrice());
            verify(products.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"2", "\"2\""})
        void namingTheCurrentVersionOrNoneGoesThrough(String header) {
            Product mouse = product("Mouse");
            setVersion(mouse, 2);
            requestNamingVersion(header);

            service.update(mouse.getId(), request("Silent Mouse", "10.00", null));

            assertEquals("Silent Mouse", mouse.getName());
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheProductAndRecordsIt() {
            Product mouse = product("Mouse");
            product("Keyboard");

            service.delete(mouse.getId());

            assertFalse(mouse.isActive());
            assertTrue(products.rows().contains(mouse));
            assertEquals(List.of("Keyboard"), names(service.list(null)));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(mouse.getId()));
            verify(products.repository(), never()).delete(mouse);
            verify(products.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Product", mouse.getId());
        }

        @Test
        void removesItsSupplierLinksButNobodyElses() {
            Product mouse = product("Mouse");
            SupplierProduct ofMouse = link(mouse, "Acme");
            SupplierProduct ofDesk = link(product("Desk"), "Woodworks");

            service.delete(mouse.getId());

            assertFalse(ofMouse.isActive());
            assertTrue(ofMouse.getSupplier().isActive());
            assertTrue(ofDesk.isActive());
        }

        @ParameterizedTest
        @EnumSource(value = ReorderStatus.class, names = {"DRAFT", "ORDERED"})
        void isRefusedWhileAReorderIsOpen(ReorderStatus status) {
            Product mouse = product("Mouse");
            SupplierProduct link = link(mouse, "Acme");
            reorders.add(new Reorder(link.getSupplier(), mouse, 5, null, status));

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.delete(mouse.getId()));

            assertEquals("Product still has open reorders", e.getReason());
            assertTrue(mouse.isActive());
            assertTrue(link.isActive());
            verifyNoInteractions(audit);
        }

        @ParameterizedTest
        @EnumSource(value = ReorderStatus.class, names = {"RECEIVED", "CANCELLED"})
        void isAllowedOnceItsReordersAreFinished(ReorderStatus status) {
            Product mouse = product("Mouse");
            reorders.add(new Reorder(link(mouse, "Acme").getSupplier(), mouse, 5, null, status));

            service.delete(mouse.getId());

            assertFalse(mouse.isActive());
        }

        @Test
        void anUnknownProductIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aProductCannotBeDeletedTwice() {
            Product mouse = product("Mouse");
            service.delete(mouse.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(mouse.getId()));

            verify(audit).record(AuditAction.DELETE, "Product", mouse.getId()); // once, not twice
        }
    }
}
