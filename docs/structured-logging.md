# Structured JSON Logging

The Order, Product, and Payment services emit one JSON event per console log line using Spring Boot's built-in Logstash structured logging format.

## Correlation ID

- Incoming requests may supply X-Correlation-ID. If absent or invalid, the service generates a UUID.
- IDs are restricted to 1-128 characters from A-Z, a-z, 0-9, dot, underscore, and hyphen.
- Each service returns the ID in its response header and places it plus the service name in SLF4J MDC.
- Order Service forwards the same ID to Product Service and Payment Service.
- Search all three services' logs for one correlationId to follow the synchronous request flow.

## Local verification

Start the services and submit an order. The response should contain X-Correlation-ID. Use a known ID:

    curl -i -H 'X-Correlation-ID: oms-demo-001' \
      -H 'Content-Type: application/json' \
      -d '{"productId":1,"quantity":1,"paymentMethod":"SUCCESS"}' \
      http://localhost:8081/orders

Find oms-demo-001 in each service's output. The service field identifies which application emitted each event.

## Operational notes

- Logs go to stdout/stderr so Docker and Kubernetes can collect them.
- Request/response bodies, credentials, bearer tokens, and payment transaction IDs are not logged.
- Hibernate show-sql is disabled to avoid duplicate SQL output.
- Datadog Agent/APM ingestion, dashboards, and alerts are not configured by this change; this prepares application logs for collection.
- No extra encoder dependency is needed; structured console logging is built into the Spring Boot versions used here.
