package com.example.warehouse_proj.common;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/**
 * Any {@link BaseRepository} backed by a map, so that services can be tested without a database.
 *
 * <pre>{@code
 * InMemoryRepository<Product, ProductRepository> products = InMemoryRepository.of(ProductRepository.class);
 * Product mouse = products.add(new Product("Wireless Mouse", BigDecimal.TEN));
 * new ProductService(products.repository(), ...);
 * }</pre>
 *
 * <p>{@link #repository()} is a Mockito mock, so calls can be verified, and a query that only one repository has can
 * be stubbed with {@code when(...)}. These {@code BaseRepository} operations work on the stored rows: save,
 * saveAndFlush, findById, findByIdAndActiveTrue, findAllByActiveTrue (with and without a page), countByActiveTrue
 * and exists(Specification). Anything else gives Mockito's empty default.
 *
 * <p>What it does not do, because that is the database's job: it does not sort pages (rows come back in the order
 * they were saved, so check the Pageable instead), does not set createdAt, updatedAt or version, and does not
 * enforce indexes or roll back. As with a managed entity, a change to a stored row shows without another save.
 *
 * <p>exists(Specification) runs the specification against each row, understanding only the criteria that
 * {@link ActiveUniqueness} builds. Any other criteria call fails the test instead of guessing an answer.
 */
public final class InMemoryRepository<T extends BaseEntity, R extends BaseRepository<T>> {

    private final Map<UUID, T> rows = new LinkedHashMap<>();
    private final R repository;

    private InMemoryRepository(Class<R> type) {
        repository = mock(type, withSettings().defaultAnswer(this::answer));
    }

    public static <T extends BaseEntity, R extends BaseRepository<T>> InMemoryRepository<T, R> of(Class<R> type) {
        return new InMemoryRepository<>(type);
    }

    public R repository() {
        return repository;
    }

    /** Stores a row as if it were already in the database; the call is not recorded on the mock. */
    public <S extends T> S add(S row) {
        rows.put(row.getId(), row);
        return row;
    }

    /** Every stored row, soft-deleted ones included. */
    public List<T> rows() {
        return List.copyOf(rows.values());
    }

    public List<T> activeRows() {
        return rows.values().stream().filter(BaseEntity::isActive).toList();
    }

    @SuppressWarnings("unchecked")
    private Object answer(InvocationOnMock invocation) throws Throwable {
        Object[] args = invocation.getArguments();
        Object first = args.length == 1 ? args[0] : null;
        return switch (invocation.getMethod().getName()) {
            case "save", "saveAndFlush" -> add((T) first);
            case "findById" -> Optional.ofNullable(rows.get((UUID) first));
            case "findByIdAndActiveTrue" -> Optional.ofNullable(rows.get((UUID) first)).filter(BaseEntity::isActive);
            case "findAllByActiveTrue" -> first == null ? activeRows() : page((Pageable) first);
            case "countByActiveTrue" -> (long) activeRows().size();
            case "exists" -> first instanceof Specification<?> specification
                    ? rows.values().stream().anyMatch(row -> matches((Specification<T>) specification, row))
                    : RETURNS_DEFAULTS.answer(invocation);
            default -> RETURNS_DEFAULTS.answer(invocation);
        };
    }

    private Page<T> page(Pageable pageable) {
        List<T> active = activeRows();
        List<T> slice = active.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        return new PageImpl<>(slice, pageable, active.size());
    }

    // ---- specifications ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private boolean matches(Specification<T> specification, T row) {
        RowCriteria criteria = new RowCriteria();
        Root<T> root = criteria.node(Root.class, row);
        Predicate result = specification.toPredicate(root, mock(CriteriaQuery.class), criteria.builder());
        return (Boolean) criteria.valueOf(result);
    }

    /** Criteria objects that, instead of building SQL, each hold the value they have for one row. */
    private static final class RowCriteria {

        private final Map<Object, Object> values = new IdentityHashMap<>();

        <N> N node(Class<N> type, Object value) {
            Answer<Object> answer = invocation -> switch (invocation.getMethod().getName()) {
                case "get" -> node(Path.class, ReflectionTestUtils.getField(value, invocation.<String>getArgument(0)));
                case "as" -> node(Expression.class, value == null ? null : value.toString());
                default -> throw unsupported(invocation);
            };
            N node = mock(type, withSettings().defaultAnswer(answer));
            values.put(node, value);
            return node;
        }

        Object valueOf(Object node) {
            if (!values.containsKey(node)) {
                throw new UnsupportedOperationException("Not a value made by these criteria: " + node);
            }
            return values.get(node);
        }

        CriteriaBuilder builder() {
            return mock(CriteriaBuilder.class, withSettings().defaultAnswer(invocation -> {
                Object[] args = invocation.getArguments(); // varargs arrive spread out
                return switch (invocation.getMethod().getName()) {
                    case "isTrue" -> node(Predicate.class, Boolean.TRUE.equals(valueOf(args[0])));
                    case "equal" -> node(Predicate.class, Objects.equals(valueOf(args[0]), args[1]));
                    case "notEqual" -> node(Predicate.class, !Objects.equals(valueOf(args[0]), args[1]));
                    case "and" -> node(Predicate.class,
                            Arrays.stream(args).allMatch(arg -> (Boolean) valueOf(arg)));
                    case "trim" -> node(Expression.class, text(args[0]).trim());
                    case "lower" -> node(Expression.class, text(args[0]).toLowerCase());
                    default -> throw unsupported(invocation);
                };
            }));
        }

        private String text(Object node) {
            return String.valueOf(valueOf(node));
        }

        private static UnsupportedOperationException unsupported(InvocationOnMock invocation) {
            return new UnsupportedOperationException(
                    "InMemoryRepository cannot evaluate the criteria call " + invocation.getMethod().getName());
        }
    }
}
