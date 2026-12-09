# Code conventions

Every pattern here exists in a running service; the path after each heading is the example to read before
writing your own. Package root: `com.multivendor.marketplace.<pkg>`.

## Package layout

```
<pkg>/
  <Name>ServiceApplication.java
  <Name>ErrorCode.java
  config/     SecurityConfig, ApiDocsConfig, <Name>Properties, ClientsConfig
  <aggregate>/   entity, repository, service, commands, status enum    (one package per aggregate)
  event/      <Name>Events (publishing), <Type>Handler (consuming)
  client/     @HttpExchange interfaces for other services
  query/      <Name>QueryMapper (+ XML), <Name>Rows, <Name>QueryService, cursors
  web/        controllers; web/dto/<Name>Dtos with request and response records
```

Controllers are thin: they validate, call one service method, and wrap the result. Business rules live in
services and entities; SQL lives in mappers and repositories.

## Error codes
Example: `catalog-service/.../CatalogErrorCode.java`

```java
PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND, "Product not found."),
SKU_ALREADY_EXISTS(HttpStatus.CONFLICT, "A variant with this SKU already exists."),
INVALID_STATUS_TRANSITION(HttpStatus.UNPROCESSABLE_CONTENT, "This action is not allowed in the current status."),
```

- 404 for missing or not-yours, 409 for duplicates and races, 422 for business-rule refusals, 400 only via
  validation. `BusinessException.invalidField("field", "Code", "must ...")` reports a rule on one field.
- `CommonErrorCode` already covers UNAUTHORIZED, FORBIDDEN, NOT_FOUND, CONCURRENT_MODIFICATION,
  VALIDATION_FAILED, UPSTREAM_ERROR, GATEWAY_TIMEOUT, SERVICE_UNAVAILABLE and so on; never redefine them.

## Entities (writes)
Example: `catalog-service/.../product/Product.java`, `ProductVariant.java`

```java
@Entity
@Table(name = "orders")
public class Order extends BaseEntity {          // id (UUIDv7), created_at, updated_at, version

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OrderStatus status;

    protected Order() {                           // for JPA only
    }

    public Order(UUID customerId, ...) { ... }    // a valid object from the start

    public void cancel(String reason, Instant now) {   // behaviour, not setters
        status = status.transitionTo(OrderStatus.CANCELLED);   // the enum holds the allowed transitions
        ...
    }
}
```

- Columns: `id uuid primary key, ..., created_at timestamptz not null, updated_at timestamptz not null,
  version bigint not null default 0`. Columns must match the entity types exactly (`integer` ↔ `int`;
  Hibernate validates on start-up).
- Status machines: an enum with an `ALLOWED` transition map (`vendor-service/.../VendorStatus.java`,
  `catalog-service/.../ProductStatus.java`) plus an append-only `<x>_status_history` table.
- Repositories: `interface OrderRepository extends JpaRepository<Order, UUID>`. Bulk updates use
  `@Modifying(flushAutomatically = true, clearAutomatically = true)` and also increment `version`.

## Services (transactions, access, audit)
Example: `inventory-service/.../stock/StockService.java`, `catalog-service/.../product/ProductService.java`

```java
public Order cancel(UUID orderId, String reason) {
    UUID userId = CurrentUser.require().id();              // or access.require(vendorId, PERMISSION)
    return tx.execute(status -> {                          // TransactionTemplate: no remote call inside
        Order order = orders.findByIdAndCustomerId(orderId, userId)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        order.cancel(reason, clock.instant());
        audit.record("ORDER_CANCELLED", "ORDER", orderId, Map.of("reason", reason));
        events.cancelled(order);                           // outbox, same transaction
        return order;
    });
}
```

- Inject `Clock`; never call `Instant.now()` in business code (entities' `@PrePersist` is the exception).
- `VendorAccess`:
  - `require(vendorId, permission)` returns the acting user id.
  - `requireActive(...)` additionally needs the vendor to be ACTIVE.
  - `requireNotMember(vendorId)` is for reviewers (separation of duties).
  - Permissions are vendor-service's `VendorPermission` names, e.g. `MANAGE_PRODUCTS`, `MANAGE_INVENTORY`, `MANAGE_ORDERS`.
- Races: lock rows in a deterministic order (`select ... for update` ordered by id, see
  `inventory-service/.../StockLedger.java`), or use conditional updates (`update ... where qty >= :n`) and
  check the row count. Handle `DuplicateKeyException` on idempotency keys by returning the existing result
  (`inventory-service/.../ReservationService.java`).

## Reads (MyBatis)
Example: `catalog-service/.../query/ProductQueryMapper.java` + `resources/mapper/ProductQueryMapper.xml`,
`device-service/.../query/DeviceQueryService.java`

- The mapper returns flat records (`<Name>Rows`), which map to DTOs in the controller layer.
- Filters use `<where><if test="...">`. Sorting uses a `<choose>` over a fixed set, never `${}`. `LIKE`
  input goes through `SqlLike.contains(text)`; substring search on big tables needs a `pg_trgm` GIN index.
- Keyset paging: fetch `size + 1` rows ordered by `(time desc, id desc)`, then use
  `Cursors.encode(at, id)` / `Cursors.decode(cursor)` and return `new CursorPage<>(slice, nextCursor, hasMore)`.
- Back-office pages: `Pages.request(page, size, sort, ALLOWED_SORTS, fallback)` → `QueryPage.of(...)` →
  `queryPage.toResponse(rows, total, mapper)`.
- Read methods are `@Transactional(readOnly = true)`.

## Controllers and DTOs
Example: `catalog-service/.../web/VendorProductController.java`, `web/dto/CatalogDtos.java`

```java
/** Cancel one of your orders while it is still unpaid. Signed-in customer. */
@PostMapping("/{orderId}/cancel")
public ApiResponse<OrderResponse> cancel(@PathVariable UUID orderId, @Valid @RequestBody CancelRequest body) {
    return ApiResponse.ok(OrderResponse.from(orders.cancel(orderId, body.reason())), "Order cancelled.");
}

/** Place an order from the cart. Signed-in customer. */
@PostMapping
@ResponseStatus(HttpStatus.CREATED)
public ResponseEntity<ApiResponse<OrderResponse>> place(@Valid @RequestBody PlaceOrderRequest body) {
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(..., "Order placed."));
}
```

- Paths: `/api/v1/<resource>` (customer), `/api/v1/<area>/vendors/{vendorId}/...` (vendor team),
  `/api/v1/admin/<area>/...` (staff, `@PreAuthorize("hasRole('ADMIN')")` or the specific role),
  `/internal/v1/...` (services, scope per endpoint).
- Put `@Validated` on the controller class when validating `@RequestParam`/`@PathVariable`.
  Bound every list size and string length.
- Requests and responses are records in `<Name>Dtos`. A response has a `static from(...)` factory and never
  exposes internal fields (secrets, hashes, raw account numbers, other users' data).
- Anonymous endpoints: permit them in `SecurityConfig` and annotate the method with `@SecurityRequirements`
  so Swagger shows no lock.

## Events
Publisher: `catalog-service/.../event/CatalogEvents.java`. Handler: `catalog-service/.../event/VendorUpdatedHandler.java`.

```java
// publishing: inside the business transaction (OutboxPublisher requires one)
outbox.publish("order.placed", order.getId(), new OrderPlaced(order.getId(), ...));

// consuming
@Component
public class OrderPlacedHandler implements EventHandler {
    public String eventType() { return "order.placed"; }
    public String source() { return "order-service"; }        // only this service may send it
    public void handle(EventEnvelope event) {
        OrderPlaced e = json.treeToValue(event.payload(), OrderPlaced.class);
        // idempotent upsert; skip if what is stored is newer than event.occurredAt()
    }
}
```

- Type names: `<service>.<past-tense-kebab>` (`vendor.updated`, `inventory.availability-changed`).
- The payload is a record with ids and the facts consumers need, never personal data that they don't need.
- Publisher config: `mvm.outbox.source`, `subscribers` (every type, `[ ]` allowed) and `endpoints` (subscriber →
  `${X_URL}`). The subscriber's client needs the `events.deliver` scope in auth-service.
- Consumers get `/internal/v1/events` automatically once an `EventHandler` bean exists.

## Internal calls
Example: `device-service/.../client/AuthSessionsClient.java` + `config/ClientsConfig.java`

```java
@HttpExchange("/internal/v1/stock")
public interface InventoryClient {
    @PostExchange("/reservations")
    ApiResponse<ReservationResponse> reserve(@RequestBody ReserveRequest body);
}

@Bean
InventoryClient inventoryClient(InternalRestClientFactory clients, OrderProperties p) {
    return clients.createClient(p.inventoryUrl(), InventoryClient.class);
}
// use: InternalResponses.data(inventory.reserve(request))   (throws on an error envelope)
```

The factory adds the service token, the trace id, timeouts and no-redirects, and maps downstream errors into
the envelope. Register the scope the callee requires on the caller's client in auth-service.

## Tests
Examples: `inventory-service/src/test/...` (races, expiry), `device-service/src/test/...` (events, access)

- Scaffolded: `<Name>TestSupport` (Testcontainers Postgres, `userToken(id, roles...)` for the test marketplace,
  `serviceToken(clientId, scopes)`), `ErrorCodeConventionTest`, `ApiDocsTest` and `TenantProvisioningTest`.
- Tenancy in tests (common-test): every test runs inside `TestTenant` (its schema is ready, MockMvc sends its
  `X-Tenant-Id`, SQL from the test reaches its schema). Restrict its plan with
  `testTenant.without(Feature.X)` / `testTenant.limit(Quota.Y, n)` / `testTenant.status(id, SUSPENDED)`; it is
  reset after each test. Cover each feature gate and limit you add.
  Once endpoints exist, tighten `ApiDocsTest`: the document is not empty and contains one of your codes.
- Write `<Name>FlowIntegrationTest` with `@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
  @Import(<Name>TestSupport.class)`.
  - Mock other services with `@MockitoBean` (`VendorAccess`, your HTTP interface clients).
  - Deliver events by POSTing to `/internal/v1/events` with a `serviceToken("<source>-service", "internal events.deliver")`.
- Cover:
  - the main happy path;
  - each authorization rule (anonymous, other user, non-member, wrong role, wrong scope);
  - validation;
  - idempotency (the same request twice);
  - stale or duplicate events;
  - one concurrency race where money or stock is involved (threads plus a `CountDownLatch`).
- Test-only values live in `src/test/resources/application-test.yaml`, never in main profiles.
