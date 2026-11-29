# Stockwise checklist

We take one step at a time, in order. A box is ticked only when the step works and its "Done when" check has passed.

## Decisions

All settled, and built as described.

- [x] **D1. Stock levels** (step 2). "Minimum" is the record's minimum threshold, and quantities are in base units.

  | Status | Rule | Example with minimum 20 |
  |---|---|---|
  | In stock | more than the minimum | 21 or more |
  | Warning | at or below the minimum, but more than half of it | 11 to 20 |
  | Danger | half the minimum or less, including 0 | 0 to 10 |

  With a minimum of 0, only 0 is Danger. Discontinued stays a manual setting.

- [x] **D2. What subtracts stock** (step 4). The order becoming **Shipped**, set by hand or by one of its shipments going In transit. Cancelling a shipment alone does not change stock.

- [x] **D3. Allowed order status changes** (step 3). A returned order is put on hold and can be resent.

  | From | Can change to | Stock |
  |---|---|---|
  | Pending | Confirmed | none |
  | Pending | Cancelled | none |
  | Confirmed | Pending | none |
  | Confirmed | Shipped | **subtract** |
  | Confirmed | Cancelled | none |
  | Shipped | Delivered | none |
  | Shipped | Cancelled | **add back** |
  | Shipped or Delivered | Returned | **put on hold** |
  | Returned | Shipped (resend) | **send the held goods** |
  | Returned | Cancelled | **release the held goods** |
  | Cancelled | nothing (final) | none |

- [x] **D4. Orders already shipped or delivered** (step 5). Nothing was ever subtracted for them, so changing them moves no stock. Correct their stock by hand if goods really come back.

- [x] **D5. One inventory record per product** (done), so there is only one place to subtract from and add to. Existing duplicates are merged.

- [x] **D6. Returns are whole orders** (step 5). Returning only some items comes later.

## Part A: stock flow

### Step 0. Safe place to test

Starting the backend applies new migrations to whatever database `.env` points at.

- [ ] Point `.env` at a development copy of the database
- [ ] Start the backend and frontend once to confirm both run on your data

**Done when:** the app runs against a database that is safe to change. (Everything below was checked on a temporary database.)

### Step 1. Stock movement history

- [x] Migration `V26`: table `stock_movements` (order or reorder, type, change to available and held, quantities afterwards, who)
- [x] Merge duplicate inventory records, then allow only one active record per product (D5, migration `V24`)
- [x] One reusable `StockService` is the only code changing quantities: it locks the record, refuses to go below 0 and writes the movement
- [x] Hand edits on the Inventory page go through it and are recorded
- [x] A History button on each inventory record
- [x] Tests: add, subtract, not enough stock, movement recorded

**Done when:** every quantity change leaves a movement row. Checked: the history adds up to the stock.

### Step 2. In stock, Warning, Danger

- [x] `WARNING` and `DANGER` replace `LOW_STOCK` and `OUT_OF_STOCK` (D1)
- [x] Status is calculated from quantity and minimum every time either changes
- [x] Migration recalculates existing rows and renames old alert types
- [x] Inventory form has a "Discontinued" choice instead of a status dropdown
- [x] A stock listener alerts people who may view inventory when a product drops to Warning or Danger
- [x] Colours, labels and sample data updated
- [x] Tests: the boundaries and discontinued

**Done when:** a product with 0 on hand shows Danger, and no screen or API call can mark it In stock.

### Step 3. Order status rules

- [x] `RETURNED` added, with its colour
- [x] Only the changes in the D3 table are accepted
- [x] A new order can only start as Pending or Confirmed
- [x] An order with no items cannot be Shipped
- [x] A Shipped, Delivered or Returned order cannot be deleted
- [x] Buttons and dropdowns offer only the allowed next statuses
- [x] Returned orders count as closed and are left out of revenue
- [x] Tests: allowed and refused changes

**Done when:** a Delivered order cannot go back to Pending, from the screen or the API.

### Step 4. Subtract stock when shipped

- [x] Changing to Shipped subtracts every item, converted to base units
- [x] All or nothing: if anything is short, nothing changes and the message names it
- [x] Never subtracts twice, even when several people ship at once
- [x] A shipment going In transit ships its Confirmed order, or resends its Returned one
- [x] No new shipments for Delivered or Cancelled orders
- [x] Order lines and the projection round unit conversions the same way
- [x] Tests: ship, ship twice, short stock, mixed units, shipment trigger

**Done when:** shipping 5 of a product with 30 on hand leaves 25, and saving again leaves 25.

### Step 5. Cancel, return and resend

- [x] Cancelling a Shipped order adds back exactly what was taken
- [x] A return puts the goods on hold, not available to other orders
- [x] Resending uses the held goods; cancelling a return releases them
- [x] Cancelling a Pending or Confirmed order changes nothing
- [x] Never adds back twice
- [x] Orders shipped before this change move nothing (D4)
- [x] Tests for each of the above

**Done when:** 30, ship 5, return gives 25 available and 5 held; cancelling the return gives 30 again.

### Step 6. Receiving a reorder adds stock

- [x] Marking Received adds the quantity, converted to base units, and the status is recalculated
- [x] A product with no inventory record gets one
- [x] Only an Ordered reorder can be Received, and only once
- [x] An Ordered reorder can still be received or cancelled after its supplier link or unit was removed
- [x] Confirmation and success messages updated
- [x] Tests: receive at 0, receive in cases, receive twice, draft cannot be received

**Done when:** a product at 0 that receives 5 with a minimum of 20 shows 5 and Danger. Receiving 120 more shows In stock.

### Step 7. Live updates

Java's counterpart of SignalR is Spring WebSocket with STOMP.

- [x] After a stock change is saved, it is sent to `/user/queue/inventory`, only to users who may view inventory
- [x] One WebSocket connection shared by notifications and stock updates
- [x] Inventory, dashboard, analytics, orders, reorders and order items refresh by themselves
- [x] Reload after a reconnect so nothing is missed

**Done when:** a change made elsewhere appears on an open screen without a refresh, and a refused change sends nothing.

## Part B: records that get stuck

- [x] **Deleted customer.** Deleting stays allowed, because it only hides the customer (soft delete)
  - [x] Their orders can still be updated, keeping the same customer
  - [x] Orders, shipments, search and the PDF report still show the name, marked "(deleted)"
  - [x] A deleted customer cannot be chosen for a new order, or moved onto another order
  - [x] Deleted customers are not listed in the customer dropdown. Editing their order still shows the name in the box
- [x] **Deleted unit of measure.** Deleting stays allowed
  - [x] Reorders, inventory records, order items and unit conversions that use it can still be saved
  - [x] Such a reorder can be marked received (adding the quantity to stock is Part A, step 6)
  - [x] Existing records still show the unit's name, marked "(deleted)"
  - [x] A deleted unit cannot be chosen for anything new
- [x] **Removed supplier-product link.** Removing it stays allowed
  - [x] An open reorder for that pair can still be received or cancelled
  - [x] A draft cannot be marked ordered, and no new reorder can be made for the pair
- [x] **Deleted product.** Deleting stays allowed (not while it has open reorders)
  - [x] Its inventory records and order items can still be edited
  - [x] It cannot be added to new inventory, orders or reorders, and is not listed in dropdowns
  - [x] It keeps its unit conversions, so existing orders still convert
  - [x] Its stock leaves the projection unless an open order still needs it
- [x] **Unit hierarchy.** Every unit has a level, 1 (highest) to 5 (lowest)
  - [x] Conversions only go from a higher unit to a lower one, so they cannot loop
  - [x] One conversion per unit for each product, and one for all products
  - [x] Existing duplicates and loops are switched off by migration `V23`
- [x] **Low stock** means at or below the minimum
- [ ] A deleted product cannot be removed from a container, so the container cannot be deleted

## Part C: security and access

- [ ] Only an admin can change an admin account or grant the admin role
- [ ] A user cannot add permissions to their own role
- [ ] The orders report needs `orders:view`, the customers report `customers:view`
- [ ] Order notifications go only to users who may view orders
- [ ] Change-password screen for signed-in users
- [ ] Password reset sends real email
- [ ] Signing in on a second device keeps the first signed in, and two tabs refreshing at once stay signed in
- [ ] History records sign-ins, password resets and what changed
- [ ] The login limit sees real client addresses behind a proxy

## Part D: data integrity and scale

- [x] Two people editing the same record cannot silently overwrite each other (`@Version` and `If-Match`)
- [x] Database unique rules for truck plates, order items and one inventory record per product
- [x] Rate limiting: 300 requests a minute per account, 60 per address when signed out
- [x] API versioning: every route is under `/api/v1`
- [ ] Dropdowns, reports and the projection stop loading whole tables
- [ ] Old notifications are cleared out
- [ ] History can page past the latest 500 entries
- [ ] Shipments prevent double-booking a truck and update its status

## Part E: missing features

- [ ] Stock movement screen, picking and transfers between containers
- [ ] Keep container quantities and inventory in agreement
- [ ] Reserve stock for confirmed orders
- [ ] Order total calculated from its items
- [x] The new reorder form takes several products at once, each saved as its own reorder
- [x] Picking a product there fills "Sold as" with the unit on its inventory record, and it can be changed
- [ ] One reorder holding several products, and partial receipts
- [ ] Partial returns
- [ ] Restore deleted records
- [ ] CSV import and export
- [ ] Column sorting in tables

## Part F: project readiness

- [x] README with setup steps
- [ ] Screenshots in the README
- [ ] Database tests run on a throwaway database (Testcontainers)
- [ ] Automated build and tests on every push
- [ ] Frontend tests and linting
- [ ] Dockerfile, health endpoint and API docs
- [ ] Sample data is off unless asked for (`SEED_DATA`)
- [ ] Error screen instead of a blank page when the frontend crashes
