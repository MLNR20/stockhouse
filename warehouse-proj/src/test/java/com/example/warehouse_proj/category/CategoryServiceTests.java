package com.example.warehouse_proj.category;

import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.common.InMemoryRepository;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Creating, reading, updating and deleting categories, over an in-memory repository: no database. */
class CategoryServiceTests {

    private final InMemoryRepository<Category, CategoryRepository> categories =
            InMemoryRepository.of(CategoryRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final CategoryService service =
            new CategoryService(categories.repository(), audit, new PaginationService());

    /** findAll is not one of the operations InMemoryRepository answers, so it is answered from the same rows. */
    @BeforeEach
    void answerFindAll() {
        when(categories.repository().findAll()).thenAnswer(call -> categories.rows());
    }

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Category category(String name) {
        return categories.add(new Category(name, null));
    }

    private static CategoryDtos.Request request(String name, String description) {
        return new CategoryDtos.Request(name, description);
    }

    private static List<String> names(List<CategoryDtos.Response> responses) {
        return responses.stream().map(CategoryDtos.Response::name).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheCategoryWithATrimmedNameAndDescriptionAndRecordsIt() {
            CategoryDtos.Response created = service.create(request("  Electronics  ", "  Gadgets and cables "));

            Category stored = categories.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("Electronics", stored.getName());
            assertEquals("Gadgets and cables", stored.getDescription());
            assertEquals("Electronics", created.name());
            assertEquals("Gadgets and cables", created.description());
            assertTrue(created.active());
            verify(categories.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Category", created.id());
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void aBlankDescriptionIsKeptAsNone(String description) {
            CategoryDtos.Response created = service.create(request("Electronics", description));

            assertNull(created.description());
        }

        @ParameterizedTest
        @ValueSource(strings = {"Electronics", "electronics", "  ELECTRONICS "})
        void aNameAnActiveCategoryHasIsRefusedIgnoringCaseAndSpaces(String name) {
            category("Electronics");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.create(request(name, null)));

            assertEquals("A category named \"" + name.trim() + "\" already exists", e.getReason());
            assertEquals(1, categories.rows().size());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedCategorysNameCanBeUsedAgain() {
            category("Electronics").setActive(false);

            service.create(request("Electronics", null));

            assertEquals(2, categories.rows().size());
            assertEquals(1, categories.activeRows().size());
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoCategories() {
            assertEquals(List.of(), service.list(false));
        }

        @Test
        void leavesOutDeletedCategoriesByDefault() {
            category("Electronics");
            category("Furniture");
            category("Old Stock").setActive(false);

            assertEquals(List.of("Electronics", "Furniture"), names(service.list(false)));
        }

        @Test
        void canIncludeDeletedCategoriesAndMarksThem() {
            category("Electronics");
            category("Old Stock").setActive(false);

            List<CategoryDtos.Response> listed = service.list(true);

            assertEquals(List.of("Electronics", "Old Stock"), names(listed));
            assertTrue(listed.get(0).active());
            assertFalse(listed.get(1).active());
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveCategoriesAndTheTotals() {
            category("Electronics");
            category("Furniture");
            category("Old Stock").setActive(false);
            category("Tools");

            PageResponse<CategoryDtos.Response> page = service.page(new PageQuery(1, 2, "name", "asc", null));

            assertEquals(List.of("Tools"), names(page.items()));
            assertEquals(1, page.page());
            assertEquals(2, page.size());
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
        void returnsTheCategory() {
            Category electronics = categories.add(new Category("Electronics", "Gadgets"));

            CategoryDtos.Response found = service.get(electronics.getId());

            assertEquals(electronics.getId(), found.id());
            assertEquals("Electronics", found.name());
            assertEquals("Gadgets", found.description());
        }

        @Test
        void anUnknownCategoryIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Category not found", e.getReason());
        }

        @Test
        void aDeletedCategoryIsNotFound() {
            Category old = category("Old Stock");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(old.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesNameAndDescriptionAndRecordsIt() {
            Category electronics = categories.add(new Category("Electronics", "Gadgets"));

            CategoryDtos.Response saved = service.update(electronics.getId(), request("  Devices ", " Phones "));

            assertEquals("Devices", electronics.getName());
            assertEquals("Phones", electronics.getDescription());
            assertEquals("Devices", saved.name());
            assertEquals(1, categories.rows().size());
            verify(categories.repository()).saveAndFlush(electronics);
            verify(audit).record(AuditAction.UPDATE, "Category", electronics.getId());
        }

        @Test
        void aBlankDescriptionRemovesTheOneItHad() {
            Category electronics = categories.add(new Category("Electronics", "Gadgets"));

            service.update(electronics.getId(), request("Electronics", "  "));

            assertNull(electronics.getDescription());
        }

        @Test
        void canKeepItsOwnNameOrOnlyChangeItsCase() {
            Category electronics = category("Electronics");

            service.update(electronics.getId(), request("ELECTRONICS", null));

            assertEquals("ELECTRONICS", electronics.getName());
        }

        @Test
        void cannotTakeTheNameOfAnotherActiveCategory() {
            Category electronics = category("Electronics");
            category("Furniture");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(electronics.getId(), request("furniture", null)));

            assertEquals("A category named \"furniture\" already exists", e.getReason());
            assertEquals("Electronics", electronics.getName());
            verify(categories.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void canTakeTheNameOfADeletedCategory() {
            Category electronics = category("Electronics");
            category("Furniture").setActive(false);

            service.update(electronics.getId(), request("Furniture", null));

            assertEquals("Furniture", electronics.getName());
        }

        @Test
        void anUnknownCategoryIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(UUID.randomUUID(), request("Tools", null)));

            assertEquals(List.of(), categories.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedCategoryIsNotFoundAndStaysAsItWas() {
            Category old = category("Old Stock");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(old.getId(), request("Tools", null)));

            assertEquals("Old Stock", old.getName());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Category electronics = category("Electronics");
            setVersion(electronics, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT,
                    () -> service.update(electronics.getId(), request("Devices", null)));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("Electronics", electronics.getName());
            verify(categories.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheCategoryAndRecordsIt() {
            Category electronics = category("Electronics");
            category("Furniture");

            service.delete(electronics.getId());

            assertFalse(electronics.isActive());
            assertTrue(categories.rows().contains(electronics));
            assertEquals(List.of("Furniture"), names(service.list(false)));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(electronics.getId()));
            verify(categories.repository(), never()).delete(any(Category.class));
            verify(categories.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Category", electronics.getId());
        }

        @Test
        void anUnknownCategoryIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aCategoryCannotBeDeletedTwice() {
            Category electronics = category("Electronics");
            service.delete(electronics.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(electronics.getId()));

            verify(audit).record(AuditAction.DELETE, "Category", electronics.getId()); // once, not twice
        }
    }

    @Nested
    class RequestValidation {

        @Test
        void acceptsANameWithOrWithoutADescription() {
            assertEquals(Set.of(), invalidFields(request("Electronics", null)));
            assertEquals(Set.of(), invalidFields(request("Electronics", "Gadgets")));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void requiresAName(String name) {
            assertEquals(Set.of("name"), invalidFields(request(name, null)));
        }

        @Test
        void limitsTheNameTo100AndTheDescriptionTo500Characters() {
            assertEquals(Set.of(), invalidFields(request("x".repeat(100), "y".repeat(500))));
            assertEquals(Set.of("name"), invalidFields(request("x".repeat(101), null)));
            assertEquals(Set.of("description"), invalidFields(request("Electronics", "y".repeat(501))));
        }
    }
}
