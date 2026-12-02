package com.example.warehouse_proj.customer;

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

/** Creating, reading, updating and deleting customers, over an in-memory repository: no database. */
class CustomerServiceTests {

    private final InMemoryRepository<Customer, CustomerRepository> customers =
            InMemoryRepository.of(CustomerRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final CustomerService service =
            new CustomerService(customers.repository(), audit, new PaginationService());

    @AfterEach
    void forgetTheRequest() {
        clearRequest();
    }

    private Customer customer(String firstName, String lastName) {
        return customers.add(new Customer(firstName, lastName, "x@example.com", "555-0100", "1 Main St"));
    }

    private static CustomerDtos.Request request(String firstName, String lastName, String email, String phone,
                                                String address) {
        return new CustomerDtos.Request(firstName, lastName, email, phone, address);
    }

    private static CustomerDtos.Request validRequest() {
        return request("Ada", "Lovelace", "ada@example.com", "555-0101", "2 Side St");
    }

    private static List<String> firstNames(List<CustomerDtos.Response> responses) {
        return responses.stream().map(CustomerDtos.Response::firstName).toList();
    }

    @Nested
    class Create {

        @Test
        void savesTheCustomerWithEveryFieldTrimmedAndRecordsIt() {
            CustomerDtos.Response created = service.create(
                    request("  Ada ", " Lovelace  ", " ada@example.com ", " 555-0101 ", "  2 Side St "));

            Customer stored = customers.repository().findByIdAndActiveTrue(created.id()).orElseThrow();
            assertEquals("Ada", stored.getFirstName());
            assertEquals("Lovelace", stored.getLastName());
            assertEquals("ada@example.com", stored.getEmail());
            assertEquals("555-0101", stored.getPhoneNumber());
            assertEquals("2 Side St", stored.getAddress());
            assertEquals("Ada", created.firstName());
            assertEquals("2 Side St", created.address());
            assertTrue(created.active());
            verify(customers.repository()).save(stored);
            verify(audit).record(AuditAction.CREATE, "Customer", created.id());
        }

        @Test
        void twoCustomersMayShareTheSameDetails() {
            service.create(validRequest());
            service.create(validRequest());

            assertEquals(2, customers.activeRows().size());
        }
    }

    @Nested
    class ReadList {

        @Test
        void isEmptyWhenThereAreNoCustomers() {
            assertEquals(List.of(), service.list());
        }

        @Test
        void leavesOutDeletedCustomers() {
            customer("Ada", "Lovelace");
            customer("Grace", "Hopper");
            customer("Old", "Customer").setActive(false);

            assertEquals(List.of("Ada", "Grace"), firstNames(service.list()));
        }

        @Test
        void aPageHoldsOneSliceOfTheActiveCustomersAndTheTotals() {
            customer("Ada", "Lovelace");
            customer("Grace", "Hopper");
            customer("Old", "Customer").setActive(false);
            customer("Linus", "Torvalds");

            PageResponse<CustomerDtos.Response> page =
                    service.page(new PageQuery(1, 2, "lastName", "asc", null));

            assertEquals(List.of("Linus"), firstNames(page.items()));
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
        void returnsTheCustomer() {
            Customer ada = customer("Ada", "Lovelace");

            CustomerDtos.Response found = service.get(ada.getId());

            assertEquals(ada.getId(), found.id());
            assertEquals("Ada", found.firstName());
            assertEquals("Lovelace", found.lastName());
            assertEquals("x@example.com", found.email());
        }

        @Test
        void anUnknownCustomerIsNotFound() {
            var e = assertRefused(HttpStatus.NOT_FOUND, () -> service.get(UUID.randomUUID()));

            assertEquals("Customer not found", e.getReason());
        }

        @Test
        void aDeletedCustomerIsNotFound() {
            Customer old = customer("Old", "Customer");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(old.getId()));
        }
    }

    @Nested
    class Update {

        @Test
        void changesEveryFieldTrimmedAndRecordsIt() {
            Customer ada = customer("Ada", "Lovelace");

            CustomerDtos.Response saved = service.update(ada.getId(),
                    request(" Grace ", " Hopper ", " grace@example.com ", " 555-0199 ", " 9 Navy Yd "));

            assertEquals("Grace", ada.getFirstName());
            assertEquals("Hopper", ada.getLastName());
            assertEquals("grace@example.com", ada.getEmail());
            assertEquals("555-0199", ada.getPhoneNumber());
            assertEquals("9 Navy Yd", ada.getAddress());
            assertEquals("Grace", saved.firstName());
            assertEquals(1, customers.rows().size());
            verify(customers.repository()).saveAndFlush(ada);
            verify(audit).record(AuditAction.UPDATE, "Customer", ada.getId());
        }

        @Test
        void anUnknownCustomerIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(UUID.randomUUID(), validRequest()));

            assertEquals(List.of(), customers.rows());
            verifyNoInteractions(audit);
        }

        @Test
        void aDeletedCustomerIsNotFoundAndStaysAsItWas() {
            Customer old = customer("Old", "Customer");
            old.setActive(false);

            assertRefused(HttpStatus.NOT_FOUND, () -> service.update(old.getId(), validRequest()));

            assertEquals("Old", old.getFirstName());
            verifyNoInteractions(audit);
        }

        @Test
        void basedOnAnOldVersionIsRefusedAndChangesNothing() {
            Customer ada = customer("Ada", "Lovelace");
            setVersion(ada, 2);
            requestNamingVersion("1");

            var e = assertRefused(HttpStatus.CONFLICT, () -> service.update(ada.getId(), validRequest()));

            assertEquals(ExpectedVersion.CHANGED_MESSAGE, e.getReason());
            assertEquals("x@example.com", ada.getEmail());
            verify(customers.repository(), never()).saveAndFlush(any());
            verifyNoInteractions(audit);
        }

        @Test
        void namingTheCurrentVersionGoesThrough() {
            Customer ada = customer("Ada", "Lovelace");
            setVersion(ada, 2);
            requestNamingVersion("2");

            service.update(ada.getId(), validRequest());

            assertEquals("ada@example.com", ada.getEmail());
        }
    }

    @Nested
    class Delete {

        @Test
        void keepsTheRowButHidesTheCustomerAndRecordsIt() {
            Customer ada = customer("Ada", "Lovelace");
            customer("Grace", "Hopper");

            service.delete(ada.getId());

            assertFalse(ada.isActive());
            assertTrue(customers.rows().contains(ada));
            assertEquals(List.of("Grace"), firstNames(service.list()));
            assertRefused(HttpStatus.NOT_FOUND, () -> service.get(ada.getId()));
            verify(customers.repository(), never()).delete(any(Customer.class));
            verify(customers.repository(), never()).deleteById(any());
            verify(audit).record(AuditAction.DELETE, "Customer", ada.getId());
        }

        @Test
        void anUnknownCustomerIsNotFound() {
            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(UUID.randomUUID()));

            verifyNoInteractions(audit);
        }

        @Test
        void aCustomerCannotBeDeletedTwice() {
            Customer ada = customer("Ada", "Lovelace");
            service.delete(ada.getId());

            assertRefused(HttpStatus.NOT_FOUND, () -> service.delete(ada.getId()));

            verify(audit).record(AuditAction.DELETE, "Customer", ada.getId()); // once, not twice
        }
    }

    @Nested
    class RequestValidation {

        @Test
        void acceptsACompleteRequestAndNamesWithAccents() {
            assertEquals(Set.of(), invalidFields(validRequest()));
            assertEquals(Set.of(), invalidFields(request("José", "Zoë", "a@b.co", "1", "x")));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void requiresEveryField(String blank) {
            assertEquals(Set.of("firstName", "lastName", "email", "phoneNumber", "address"),
                    invalidFields(request(blank, blank, blank, blank, blank)));
        }

        @ParameterizedTest
        @ValueSource(strings = {"A", "Ann1", "Mary Ann", "Jean-Luc", "O'Neil"})
        void namesNeedAtLeastTwoLettersAndNothingElse(String name) {
            assertEquals(Set.of("firstName", "lastName"),
                    invalidFields(request(name, name, "a@b.co", "1", "x")));
        }

        @Test
        void theEmailMustLookLikeAnEmail() {
            assertEquals(Set.of("email"),
                    invalidFields(request("Ada", "Lovelace", "not-an-email", "1", "x")));
        }

        @Test
        void limitsTheLengthOfEachField() {
            assertEquals(Set.of("firstName", "lastName", "phoneNumber", "address"),
                    invalidFields(request("a".repeat(101), "b".repeat(101), "a@b.co", "1".repeat(31),
                            "x".repeat(501))));
            assertEquals(Set.of(),
                    invalidFields(request("a".repeat(100), "b".repeat(100), "a@b.co", "1".repeat(30),
                            "x".repeat(500))));
        }
    }
}
