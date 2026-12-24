# Saga Orchestration and Idempotency

## Successful order flow

1. Order Service persists the order as `CREATED`.
2. Product Service reserves inventory for the order.
3. Order Service persists `INVENTORY_RESERVED`.
4. Order Service persists `PAYMENT_PENDING` and requests payment.
5. Payment Service stores one result per orderId.
6. On payment success, Order Service persists `PAYMENT_COMPLETED`.
7. Product Service confirms the reservation.
8. Order Service persists `CONFIRMED`.

## Payment-decline compensation

When payment is declined, Order Service persists `COMPENSATING`, asks Product
Service to release the reservation, and then persists `PAYMENT_FAILED`.
If release cannot be completed, the order is marked `COMPENSATION_FAILED` and
can be retried through the resume endpoint.

## Idempotency

- Send an `Idempotency-Key` header with `POST /orders`. Repeating the same
  key and same request resumes/returns the same order. Reusing the key with
  different order details is rejected.
- Product Service uses a unique reservation orderId and conditional stock
  updates. Reservation transitions are conditional database updates.
- Payment Service enforces one payment record per orderId and returns the
  existing result on an identical retry.
- Refund requests are idempotent: an already-refunded payment returns REFUNDED.

## Resume

For an order in a non-terminal status, call:

```http
POST /orders/{orderId}/resume
```

The orchestrator retries the next incomplete operation based on persisted
order status. It does not create a second order.

## Payment simulation and production boundary

The project currently simulates payment success/failure using CARD, UPI, and
FAIL. A production payment integration must pass a provider-level idempotency
key to the external payment gateway and reconcile ambiguous outcomes. The
current design persists Saga progress and allows explicit resume, but it is
not a fully automated durable workflow engine; production systems typically
add scheduled retries, an outbox/inbox, monitoring, and reconciliation.
