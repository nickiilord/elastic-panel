#!/usr/bin/env python3
"""本地模拟 Elasticsearch 服务，仅用于 elastic-panel 的开发与界面验证。

支持根信息、_cat/indices、_search、_count、_mapping、_settings、_stats、
_validate/query、_analyze、_field_caps 等只读端点，以及常见的查询 DSL 子集。
它不是 Elasticsearch 的完整实现，不用于生产环境。
"""

from __future__ import annotations

import argparse
import fnmatch
import json
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

CLUSTER_NAME = "elastic-panel-demo"
CLUSTER_UUID = "demo-cluster-uuid"
ES_VERSION = "8.18.0"


def doc(doc_id: str, **source):
    return {"_id": doc_id, "_source": source}


LOGS = [
    doc("log-0001", **{"@timestamp": "2026-12-28T09:12:31.482Z", "level": "info", "service": "gateway",
                       "message": "GET /api/v1/orders/ord_1024 completed", "trace_id": "tr-8f3a1c",
                       "duration_ms": 42, "status_code": 200, "user_id": "u_2048", "host": "gw-01",
                       "method": "GET", "path": "/api/v1/orders/ord_1024"}),
    doc("log-0002", **{"@timestamp": "2026-12-28T09:12:33.117Z", "level": "error", "service": "payment-service",
                       "message": "Payment callback timeout after 3000ms for order ord_1024", "trace_id": "tr-8f3a1c",
                       "duration_ms": 3004, "status_code": 504, "user_id": "u_2048", "host": "pay-02",
                       "method": "POST", "path": "/internal/payments/callback"}),
    doc("log-0003", **{"@timestamp": "2026-12-28T09:12:35.902Z", "level": "warn", "service": "inventory-service",
                       "message": "Stock reservation retry 2 for sku SKU-8841", "trace_id": "tr-2b7d90",
                       "duration_ms": 812, "status_code": 409, "user_id": "u_3310", "host": "inv-01",
                       "method": "POST", "path": "/internal/stock/reserve"}),
    doc("log-0004", **{"@timestamp": "2026-12-28T09:13:02.245Z", "level": "info", "service": "order-service",
                       "message": "Order ord_1025 created with 3 items", "trace_id": "tr-51c0e2",
                       "duration_ms": 128, "status_code": 201, "user_id": "u_3310", "host": "order-01",
                       "method": "POST", "path": "/api/v1/orders"}),
    doc("log-0005", **{"@timestamp": "2026-12-28T09:13:04.771Z", "level": "error", "service": "order-service",
                       "message": "Database connection timeout while saving order ord_1025", "trace_id": "tr-51c0e2",
                       "duration_ms": 5001, "status_code": 500, "user_id": "u_3310", "host": "order-01",
                       "method": "POST", "path": "/api/v1/orders"}),
    doc("log-0006", **{"@timestamp": "2026-12-28T09:13:10.008Z", "level": "info", "service": "search-service",
                       "message": "Search query completed for keyword wireless headphones", "trace_id": "tr-a1e4f6",
                       "duration_ms": 87, "status_code": 200, "user_id": "u_1182", "host": "search-03",
                       "method": "GET", "path": "/api/v1/search"}),
    doc("log-0007", **{"@timestamp": "2026-12-28T09:13:12.640Z", "level": "warn", "service": "gateway",
                       "message": "Rate limit approaching for client 10.20.3.18", "trace_id": "tr-c9d2b1",
                       "duration_ms": 3, "status_code": 429, "user_id": "u_1182", "host": "gw-02",
                       "method": "GET", "path": "/api/v1/products"}),
    doc("log-0008", **{"@timestamp": "2026-12-28T09:13:15.330Z", "level": "info", "service": "auth-service",
                       "message": "User u_2048 token refreshed", "trace_id": "tr-7e6f0a",
                       "duration_ms": 21, "status_code": 200, "user_id": "u_2048", "host": "auth-01",
                       "method": "POST", "path": "/api/v1/auth/refresh"}),
    doc("log-0009", **{"@timestamp": "2026-12-28T09:13:18.512Z", "level": "error", "service": "inventory-service",
                       "message": "Failed to reserve stock for sku SKU-8841: insufficient inventory",
                       "trace_id": "tr-2b7d90", "duration_ms": 64, "status_code": 422, "user_id": "u_3310",
                       "host": "inv-02", "method": "POST", "path": "/internal/stock/reserve"}),
    doc("log-0010", **{"@timestamp": "2026-12-28T09:13:22.901Z", "level": "info", "service": "notification-service",
                       "message": "Email notification queued for user u_3310", "trace_id": "tr-51c0e2",
                       "duration_ms": 35, "status_code": 202, "user_id": "u_3310", "host": "notify-01",
                       "method": "POST", "path": "/internal/notify/email"}),
    doc("log-0011", **{"@timestamp": "2026-12-28T09:13:25.447Z", "level": "warn", "service": "payment-service",
                       "message": "Payment gateway response slow: 1850ms", "trace_id": "tr-8f3a1c",
                       "duration_ms": 1850, "status_code": 200, "user_id": "u_2048", "host": "pay-01",
                       "method": "POST", "path": "/internal/payments/charge"}),
    doc("log-0012", **{"@timestamp": "2026-12-28T09:13:28.113Z", "level": "info", "service": "gateway",
                       "message": "GET /api/v1/products?category=audio completed", "trace_id": "tr-a1e4f6",
                       "duration_ms": 56, "status_code": 200, "user_id": "u_1182", "host": "gw-01",
                       "method": "GET", "path": "/api/v1/products"}),
    doc("log-0013", **{"@timestamp": "2026-12-28T09:13:30.775Z", "level": "error", "service": "search-service",
                       "message": "Elasticsearch query timeout on index products", "trace_id": "tr-a1e4f6",
                       "duration_ms": 10002, "status_code": 504, "user_id": "u_1182", "host": "search-03",
                       "method": "GET", "path": "/api/v1/search"}),
    doc("log-0014", **{"@timestamp": "2026-12-28T09:13:33.204Z", "level": "info", "service": "order-service",
                       "message": "Order ord_1024 status changed to paid", "trace_id": "tr-8f3a1c",
                       "duration_ms": 44, "status_code": 200, "user_id": "u_2048", "host": "order-02",
                       "method": "PUT", "path": "/api/v1/orders/ord_1024/status"}),
    doc("log-0015", **{"@timestamp": "2026-12-28T09:13:36.889Z", "level": "warn", "service": "auth-service",
                       "message": "Three failed login attempts for user u_5521", "trace_id": "tr-3d9c7b",
                       "duration_ms": 12, "status_code": 401, "user_id": "u_5521", "host": "auth-02",
                       "method": "POST", "path": "/api/v1/auth/login"}),
    doc("log-0016", **{"@timestamp": "2026-12-28T09:13:40.126Z", "level": "info", "service": "gateway",
                       "message": "Health check passed", "trace_id": "tr-0a1b2c",
                       "duration_ms": 2, "status_code": 200, "user_id": "", "host": "gw-01",
                       "method": "GET", "path": "/health"}),
    doc("log-0017", **{"@timestamp": "2026-12-28T09:14:01.010Z", "level": "info", "service": "gateway",
                       "message": "POST /api/v1/cart/items completed", "trace_id": "tr-4e5f6a",
                       "duration_ms": 33, "status_code": 200, "user_id": "u_1182", "host": "gw-02",
                       "method": "POST", "path": "/api/v1/cart/items"}),
    doc("log-0018", **{"@timestamp": "2026-12-28T09:14:04.550Z", "level": "warn", "service": "inventory-service",
                       "message": "Low stock warning for sku SKU-2201", "trace_id": "tr-4e5f6a",
                       "duration_ms": 18, "status_code": 200, "user_id": "u_1182", "host": "inv-01",
                       "method": "GET", "path": "/internal/stock/SKU-2201"}),
    doc("log-0019", **{"@timestamp": "2026-12-28T09:14:08.222Z", "level": "error", "service": "notification-service",
                       "message": "SMTP connection refused while sending email", "trace_id": "tr-51c0e2",
                       "duration_ms": 1500, "status_code": 503, "user_id": "u_3310", "host": "notify-02",
                       "method": "POST", "path": "/internal/notify/email"}),
    doc("log-0020", **{"@timestamp": "2026-12-28T09:14:11.876Z", "level": "info", "service": "payment-service",
                       "message": "Refund processed for order ord_0987", "trace_id": "tr-6a7b8c",
                       "duration_ms": 210, "status_code": 200, "user_id": "u_7742", "host": "pay-02",
                       "method": "POST", "path": "/internal/payments/refund"}),
    doc("log-0021", **{"@timestamp": "2026-12-28T09:14:15.003Z", "level": "info", "service": "search-service",
                       "message": "Index refresh completed for products", "trace_id": "tr-a1e4f6",
                       "duration_ms": 145, "status_code": 200, "user_id": "", "host": "search-01",
                       "method": "POST", "path": "/internal/search/refresh"}),
    doc("log-0022", **{"@timestamp": "2026-12-28T09:14:18.640Z", "level": "warn", "service": "gateway",
                       "message": "Upstream response slow: order-service 1200ms", "trace_id": "tr-6a7b8c",
                       "duration_ms": 1200, "status_code": 200, "user_id": "u_7742", "host": "gw-01",
                       "method": "GET", "path": "/api/v1/orders/ord_0987"}),
    doc("log-0023", **{"@timestamp": "2026-12-28T09:14:21.990Z", "level": "info", "service": "auth-service",
                       "message": "User u_7742 logged in", "trace_id": "tr-6a7b8c",
                       "duration_ms": 38, "status_code": 200, "user_id": "u_7742", "host": "auth-01",
                       "method": "POST", "path": "/api/v1/auth/login"}),
    doc("log-0024", **{"@timestamp": "2026-12-28T09:14:25.412Z", "level": "error", "service": "order-service",
                       "message": "Order validation failed: missing shipping address", "trace_id": "tr-9f0e1d",
                       "duration_ms": 9, "status_code": 400, "user_id": "u_5521", "host": "order-02",
                       "method": "POST", "path": "/api/v1/orders"}),
]

ORDERS = [
    doc("ord_1024", order_id="ord_1024", customer="u_2048", status="paid", amount=1299.00, currency="CNY",
        created_at="2026-11-28T10:15:00Z", items=[{"sku": "SKU-8841", "qty": 1}, {"sku": "SKU-2201", "qty": 2}]),
    doc("ord_1025", order_id="ord_1025", customer="u_3310", status="pending", amount=458.50, currency="CNY",
        created_at="2026-11-28T11:02:00Z", items=[{"sku": "SKU-2201", "qty": 1}]),
    doc("ord_1026", order_id="ord_1026", customer="u_1182", status="shipped", amount=89.90, currency="CNY",
        created_at="2026-11-29T08:40:00Z", items=[{"sku": "SKU-3100", "qty": 1}]),
    doc("ord_1027", order_id="ord_1027", customer="u_7742", status="cancelled", amount=2399.00, currency="CNY",
        created_at="2026-11-29T14:22:00Z", items=[{"sku": "SKU-8841", "qty": 2}]),
    doc("ord_1028", order_id="ord_1028", customer="u_2048", status="paid", amount=199.00, currency="CNY",
        created_at="2026-11-30T09:05:00Z", items=[{"sku": "SKU-3100", "qty": 2}]),
]

USERS = [
    doc("u_1182", name="Lin Wei", email="lin.wei@example.com", role="customer", active=True,
        created_at="2025-03-12T08:00:00Z"),
    doc("u_2048", name="Chen Yu", email="chen.yu@example.com", role="customer", active=True,
        created_at="2025-06-20T09:30:00Z"),
    doc("u_3310", name="Wang Fang", email="wang.fang@example.com", role="customer", active=True,
        created_at="2025-09-01T12:10:00Z"),
    doc("u_7742", name="Zhao Min", email="zhao.min@example.com", role="operator", active=True,
        created_at="2026-01-15T15:45:00Z"),
]

PRODUCTS = [
    doc("SKU-8841", sku="SKU-8841", name="Wireless Headphones Pro", category="audio", price=899.00, stock=12,
        tags=["audio", "wireless", "headphones"]),
    doc("SKU-2201", sku="SKU-2201", name="USB-C Charging Cable 2m", category="accessory", price=39.90, stock=180,
        tags=["cable", "usb-c"]),
    doc("SKU-3100", sku="SKU-3100", name="Mechanical Keyboard K2", category="keyboard", price=499.00, stock=34,
        tags=["keyboard", "mechanical"]),
    doc("SKU-4102", sku="SKU-4102", name="Portable Bluetooth Speaker", category="audio", price=299.00, stock=8,
        tags=["audio", "bluetooth", "speaker"]),
]

EVENTS = [
    doc("evt-0001", actor="u_7742", action="login", resource="console", timestamp="2026-12-28T08:00:12Z",
        ip="10.20.1.15"),
    doc("evt-0002", actor="u_7742", action="update", resource="product:SKU-8841", timestamp="2026-12-28T08:05:40Z",
        ip="10.20.1.15"),
    doc("evt-0003", actor="u_2048", action="login", resource="web", timestamp="2026-12-28T08:30:03Z",
        ip="10.20.3.18"),
    doc("evt-0004", actor="u_7742", action="export", resource="orders-2026.11", timestamp="2026-12-28T08:45:21Z",
        ip="10.20.1.15"),
]

METRICS = [
    doc("metric-0001", host="gw-01", cpu=0.32, memory=0.61, timestamp="2026-12-28T09:00:00Z", service="gateway"),
    doc("metric-0002", host="gw-02", cpu=0.41, memory=0.58, timestamp="2026-12-28T09:00:00Z", service="gateway"),
    doc("metric-0003", host="order-01", cpu=0.55, memory=0.72, timestamp="2026-12-28T09:00:00Z", service="order-service"),
    doc("metric-0004", host="search-03", cpu=0.78, memory=0.83, timestamp="2026-12-28T09:00:00Z", service="search-service"),
]

INDICES = {
    "logs-app-2026.12.28": {"docs": LOGS, "size": 4_812_800, "health": "green"},
    "orders-2026.11": {"docs": ORDERS, "size": 1_048_576, "health": "green"},
    "users": {"docs": USERS, "size": 32_768, "health": "green"},
    "products": {"docs": PRODUCTS, "size": 65_536, "health": "yellow"},
    "events-audit-2026.12": {"docs": EVENTS, "size": 262_144, "health": "green"},
    "metrics-2026.12": {"docs": METRICS, "size": 524_288, "health": "green"},
}

MAPPINGS = {
    "logs-app-2026.12.28": {
        "@timestamp": {"type": "date"}, "level": {"type": "keyword"}, "service": {"type": "keyword"},
        "message": {"type": "text"}, "trace_id": {"type": "keyword"}, "duration_ms": {"type": "long"},
        "status_code": {"type": "integer"}, "user_id": {"type": "keyword"}, "host": {"type": "keyword"},
        "method": {"type": "keyword"}, "path": {"type": "keyword"},
    },
    "orders-2026.11": {
        "order_id": {"type": "keyword"}, "customer": {"type": "keyword"}, "status": {"type": "keyword"},
        "amount": {"type": "float"}, "currency": {"type": "keyword"}, "created_at": {"type": "date"},
        "items": {"type": "nested", "properties": {"sku": {"type": "keyword"}, "qty": {"type": "integer"}}},
    },
    "users": {
        "name": {"type": "text"}, "email": {"type": "keyword"}, "role": {"type": "keyword"},
        "active": {"type": "boolean"}, "created_at": {"type": "date"},
    },
    "products": {
        "sku": {"type": "keyword"}, "name": {"type": "text"}, "category": {"type": "keyword"},
        "price": {"type": "float"}, "stock": {"type": "integer"}, "tags": {"type": "keyword"},
    },
    "events-audit-2026.12": {
        "actor": {"type": "keyword"}, "action": {"type": "keyword"}, "resource": {"type": "keyword"},
        "timestamp": {"type": "date"}, "ip": {"type": "keyword"},
    },
    "metrics-2026.12": {
        "host": {"type": "keyword"}, "cpu": {"type": "float"}, "memory": {"type": "float"},
        "timestamp": {"type": "date"}, "service": {"type": "keyword"},
    },
}


class ApiError(Exception):
    def __init__(self, status: int, error_type: str, reason: str):
        super().__init__(reason)
        self.status = status
        self.error_type = error_type
        self.reason = reason


def resolve_indices(expression: str) -> list[str]:
    expression = (expression or "*").strip()
    if expression in ("*", "_all"):
        return list(INDICES.keys())
    result: list[str] = []
    for part in expression.split(","):
        part = part.strip()
        if not part:
            continue
        if "*" in part or "?" in part:
            matched = [name for name in INDICES if fnmatch.fnmatch(name, part)]
            if not matched:
                raise ApiError(404, "index_not_found_exception", f"no such index [{part}]")
            for name in matched:
                if name not in result:
                    result.append(name)
        elif part in INDICES:
            if part not in result:
                result.append(part)
        else:
            raise ApiError(404, "index_not_found_exception", f"no such index [{part}]")
    if not result:
        raise ApiError(404, "index_not_found_exception", f"no such index [{expression}]")
    return result


def get_field(source: dict, field: str):
    if field.endswith(".keyword"):
        field = field[: -len(".keyword")]
    if field in source:
        return source[field]
    current = source
    for part in field.split("."):
        if isinstance(current, dict) and part in current:
            current = current[part]
        else:
            return None
    return current


def as_text(value) -> str:
    if value is None:
        return ""
    if isinstance(value, (dict, list)):
        return json.dumps(value, ensure_ascii=False)
    return str(value)


def all_text_values(source: dict) -> list[str]:
    values: list[str] = []

    def walk(value):
        if isinstance(value, dict):
            for child in value.values():
                walk(child)
        elif isinstance(value, list):
            for child in value:
                walk(child)
        elif value is not None:
            values.append(str(value))

    walk(source)
    return values


def field_values(source: dict, field: str) -> list:
    value = get_field(source, field)
    if value is None:
        return []
    if isinstance(value, list):
        return value
    return [value]


def compare_values(actual, bound) -> int:
    try:
        left = float(actual)
        right = float(bound)
        return (left > right) - (left < right)
    except (TypeError, ValueError):
        left = str(actual)
        right = str(bound)
        return (left > right) - (left < right)


def matches_filter(source: dict, condition: dict) -> bool:
    if not isinstance(condition, dict) or not condition:
        return True
    if "bool" in condition:
        return matches_query(source, condition)
    key, spec = next(iter(condition.items()))
    if key == "exists":
        field = spec.get("field") if isinstance(spec, dict) else spec
        value = get_field(source, field)
        return value is not None
    if key == "range":
        field, bounds = next(iter(spec.items()))
        for value in field_values(source, field):
            ok = True
            for operator, bound in bounds.items():
                if isinstance(bound, str) and bound.startswith("now"):
                    continue
                comparison = compare_values(value, bound)
                if operator == "gte" and comparison < 0:
                    ok = False
                elif operator == "gt" and comparison <= 0:
                    ok = False
                elif operator == "lte" and comparison > 0:
                    ok = False
                elif operator == "lt" and comparison >= 0:
                    ok = False
            if ok:
                return True
        return False
    field, spec = next(iter(spec.items()))
    if key == "term":
        expected = spec.get("value") if isinstance(spec, dict) else spec
        return any(str(value) == str(expected) for value in field_values(source, field))
    if key == "match":
        expected = spec.get("query") if isinstance(spec, dict) else spec
        needle = str(expected).lower()
        return any(needle in as_text(value).lower() for value in field_values(source, field))
    if key == "prefix":
        expected = spec.get("value") if isinstance(spec, dict) else spec
        return any(as_text(value).startswith(str(expected)) for value in field_values(source, field))
    if key == "wildcard":
        expected = spec.get("value") if isinstance(spec, dict) else spec
        pattern = re.escape(str(expected)).replace(r"\*", ".*").replace(r"\?", ".")
        return any(re.fullmatch(pattern, as_text(value), flags=re.IGNORECASE) for value in field_values(source, field))
    return True


def matches_query(source: dict, query: dict) -> bool:
    if not query or not isinstance(query, dict):
        return True
    if "match_all" in query:
        return True
    if "bool" in query:
        body = query["bool"] or {}
        must = body.get("must", [])
        filters = body.get("filter", [])
        must_not = body.get("must_not", [])
        should = body.get("should", [])
        must = must if isinstance(must, list) else [must]
        filters = filters if isinstance(filters, list) else [filters]
        must_not = must_not if isinstance(must_not, list) else [must_not]
        should = should if isinstance(should, list) else [should]
        if not all(matches_query(source, item) for item in must):
            return False
        if not all(matches_filter(source, item) for item in filters):
            return False
        if any(matches_query(source, item) for item in must_not):
            return False
        if should and not any(matches_query(source, item) for item in should):
            return False
        return True
    if "simple_query_string" in query or "query_string" in query:
        spec = query.get("simple_query_string") or query.get("query_string") or {}
        terms = [term for term in str(spec.get("query", "")).split() if term]
        if not terms:
            return True
        fields = spec.get("fields") or ["*"]
        operator = str(spec.get("default_operator", "or")).lower()

        def term_matches(term: str) -> bool:
            needle = term.lower()
            if "*" in fields:
                return any(needle in value.lower() for value in all_text_values(source))
            return any(needle in as_text(value).lower()
                       for field in fields for value in field_values(source, field))

        return all(term_matches(term) for term in terms) if operator == "and" else any(term_matches(term) for term in terms)
    if "multi_match" in query:
        spec = query["multi_match"]
        terms = [term for term in str(spec.get("query", "")).split() if term]
        fields = spec.get("fields") or ["*"]
        operator = str(spec.get("operator", "or")).lower()

        def term_matches(term: str) -> bool:
            needle = term.lower()
            if "*" in fields:
                return any(needle in value.lower() for value in all_text_values(source))
            return any(needle in as_text(value).lower()
                       for field in fields for value in field_values(source, field))

        return all(term_matches(term) for term in terms) if operator == "and" else any(term_matches(term) for term in terms)
    if any(key in query for key in ("term", "match", "prefix", "wildcard", "exists", "range")):
        return matches_filter(source, query)
    return True


def sort_documents(documents: list[dict], sort_spec) -> list[dict]:
    if not sort_spec:
        return documents
    specs = sort_spec if isinstance(sort_spec, list) else [sort_spec]
    result = list(documents)
    for item in reversed(specs):
        if isinstance(item, str):
            field, order = item, "asc"
        elif isinstance(item, dict):
            field, value = next(iter(item.items()))
            order = value.get("order", "asc") if isinstance(value, dict) else str(value)
        else:
            continue
        reverse = str(order).lower() == "desc"

        def key(document):
            value = get_field(document["_source"], field)
            if isinstance(value, (int, float)):
                return (0, float(value))
            return (1, as_text(value))

        result.sort(key=key, reverse=reverse)
    return result


def compute_aggregations(documents: list[dict], aggs: dict) -> dict:
    result = {}
    for name, spec in (aggs or {}).items():
        if not isinstance(spec, dict) or "terms" not in spec:
            continue
        terms = spec["terms"] or {}
        field = terms.get("field", "")
        size = int(terms.get("size", 10))
        counts: dict[str, int] = {}
        for document in documents:
            for value in field_values(document["_source"], field):
                key = as_text(value)
                counts[key] = counts.get(key, 0) + 1
        buckets = [{"key": key, "doc_count": count}
                   for key, count in sorted(counts.items(), key=lambda pair: (-pair[1], pair[0]))[:size]]
        result[name] = {"doc_count_error_upper_bound": 0, "sum_other_doc_count": 0, "buckets": buckets}
    return result


def search(indices: list[str], body: dict) -> dict:
    documents = []
    for index in indices:
        for item in INDICES[index]["docs"]:
            documents.append({"_index": index, "_id": item["_id"], "_source": item["_source"]})
    query = body.get("query") or {"match_all": {}}
    matched = [document for document in documents if matches_query(document["_source"], query)]
    matched = sort_documents(matched, body.get("sort"))
    total = len(matched)
    try:
        start = max(0, int(body.get("from", 0)))
        size = max(0, int(body.get("size", 10)))
    except (TypeError, ValueError):
        raise ApiError(400, "parsing_exception", "from and size must be integers")
    page = matched[start:start + size]
    hits = [{"_index": document["_index"], "_id": document["_id"], "_score": 1.0,
             "_source": document["_source"]} for document in page]
    response = {
        "took": 12,
        "timed_out": False,
        "_shards": {"total": 1, "successful": 1, "skipped": 0, "failed": 0},
        "hits": {"total": {"value": total, "relation": "eq"},
                 "max_score": 1.0 if hits else None, "hits": hits},
    }
    aggs = body.get("aggs") or body.get("aggregations")
    if aggs:
        response["aggregations"] = compute_aggregations(matched, aggs)
    return response


def count_documents(indices: list[str], body: dict) -> dict:
    total = 0
    query = body.get("query") or {"match_all": {}}
    for index in indices:
        for item in INDICES[index]["docs"]:
            if matches_query(item["_source"], query):
                total += 1
    return {"count": total, "_shards": {"total": 1, "successful": 1, "skipped": 0, "failed": 0}}


def mapping_response(indices: list[str]) -> dict:
    return {index: {"mappings": {"properties": MAPPINGS[index]}} for index in indices}


def settings_response(indices: list[str]) -> dict:
    return {index: {"settings": {"index": {"number_of_shards": "1", "number_of_replicas": "1",
                                          "provided_name": index, "creation_date": "1735000000000"}}}
            for index in indices}


def stats_response(indices: list[str]) -> dict:
    result = {"_shards": {"total": 1, "successful": 1, "failed": 0}, "indices": {}}
    for index in indices:
        count = len(INDICES[index]["docs"])
        size = INDICES[index]["size"]
        result["indices"][index] = {
            "primaries": {"docs": {"count": count, "deleted": 0}, "store": {"size_in_bytes": size}},
            "total": {"docs": {"count": count, "deleted": 0}, "store": {"size_in_bytes": size}},
        }
    return result


def field_caps_response(indices: list[str]) -> dict:
    fields = {}
    for field, spec in MAPPINGS[indices[0]].items():
        field_type = spec.get("type", "object")
        fields[field] = {field_type: {"type": field_type, "searchable": True,
                                      "aggregatable": field_type not in ("text", "nested")}}
    return {"indices": indices, "fields": fields}


def analyze_response(body: dict) -> dict:
    text = str(body.get("text", ""))
    tokens = []
    position = 0
    for match in re.finditer(r"\S+", text):
        tokens.append({"token": match.group(0), "start_offset": match.start(), "end_offset": match.end(),
                       "type": "<ALPHANUM>", "position": position})
        position += 1
    return {"tokens": tokens}


def cat_indices() -> list[dict]:
    return [{"index": name, "health": info["health"], "status": "open",
             "docs.count": str(len(info["docs"])), "store.size": str(info["size"])}
            for name, info in INDICES.items()]


class Handler(BaseHTTPRequestHandler):
    server_version = "MockElasticsearch/1.0"

    def log_message(self, format, *args):
        return

    def send_json(self, status: int, payload):
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=UTF-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)
        print(f"{self.command} {self.path} -> {status}", flush=True)

    def send_error_json(self, error: ApiError):
        self.send_json(error.status, {"error": {"root_cause": [{"type": error.error_type, "reason": error.reason}],
                                                "type": error.error_type, "reason": error.reason},
                                       "status": error.status})

    def read_body(self) -> dict:
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0:
            return {}
        raw = self.rfile.read(length)
        try:
            parsed = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ApiError(400, "parse_exception", f"failed to parse request body: {exc}")
        if not isinstance(parsed, dict):
            raise ApiError(400, "parse_exception", "request body must be a JSON object")
        return parsed

    def do_GET(self):
        self.handle_request()

    def do_POST(self):
        self.handle_request()

    def handle_request(self):
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        query = parse_qs(parsed.query)
        try:
            if path == "/":
                self.send_json(200, {
                    "name": "mock-node-1", "cluster_name": CLUSTER_NAME, "cluster_uuid": CLUSTER_UUID,
                    "version": {"number": ES_VERSION, "build_flavor": "default", "build_type": "tar",
                                "build_hash": "mock", "build_date": "2026-12-01T00:00:00.000Z",
                                "build_snapshot": False, "lucene_version": "9.12.0",
                                "minimum_wire_compatibility_version": "7.17.0",
                                "minimum_index_compatibility_version": "7.0.0"},
                    "tagline": "You Know, for Search",
                })
                return
            if path == "/_cat/indices":
                self.send_json(200, cat_indices())
                return
            if path == "/_cluster/health":
                self.send_json(200, {"cluster_name": CLUSTER_NAME, "status": "green", "timed_out": False,
                                     "number_of_nodes": 1, "number_of_data_nodes": 1, "active_primary_shards": 6,
                                     "active_shards": 6, "relocating_shards": 0, "initializing_shards": 0,
                                     "unassigned_shards": 0})
                return
            if path == "/_cat/health":
                self.send_json(200, [{"epoch": "1798440000", "timestamp": "09:00:00", "cluster": CLUSTER_NAME,
                                      "status": "green", "node.total": "1", "node.data": "1", "shards": "6",
                                      "pri": "6", "relo": "0", "init": "0", "unassign": "0"}])
                return
            if path == "/_cat/nodes":
                self.send_json(200, [{"ip": "127.0.0.1", "heap.percent": "28", "ram.percent": "54", "cpu": "3",
                                      "name": "mock-node-1", "node.role": "cdfhilmrstw", "master": "*"}])
                return

            parts = [part for part in path.split("/") if part]
            if not parts:
                raise ApiError(404, "resource_not_found_exception", "unknown path")
            if parts[0] == "_search":
                indices = resolve_indices("*")
                body = self.read_body() if self.command == "POST" else {}
                self.send_json(200, search(indices, body))
                return
            if parts[0] == "_count":
                indices = resolve_indices("*")
                body = self.read_body() if self.command == "POST" else {}
                self.send_json(200, count_documents(indices, body))
                return
            if parts[0] == "_mapping":
                self.send_json(200, mapping_response(resolve_indices("*")))
                return
            if parts[0] == "_settings":
                self.send_json(200, settings_response(resolve_indices("*")))
                return
            if parts[0] == "_stats":
                self.send_json(200, stats_response(resolve_indices("*")))
                return
            if parts[0] == "_field_caps":
                self.send_json(200, field_caps_response(resolve_indices("*")))
                return
            if parts[0] == "_validate" and len(parts) > 1 and parts[1] == "query":
                self.read_body()
                self.send_json(200, {"valid": True, "_shards": {"total": 1, "successful": 1, "failed": 0}})
                return
            if parts[0] == "_analyze":
                self.send_json(200, analyze_response(self.read_body()))
                return

            index_expression = parts[0]
            indices = resolve_indices(index_expression)
            if len(parts) == 1:
                self.send_json(200, {index: {"aliases": {}, "mappings": {"properties": MAPPINGS[index]},
                                             "settings": settings_response([index])[index]["settings"]}
                                     for index in indices})
                return
            endpoint = "/".join(parts[1:])
            if endpoint == "_search":
                body = self.read_body() if self.command == "POST" else {}
                self.send_json(200, search(indices, body))
                return
            if endpoint == "_count":
                body = self.read_body() if self.command == "POST" else {}
                self.send_json(200, count_documents(indices, body))
                return
            if endpoint == "_mapping":
                self.send_json(200, mapping_response(indices))
                return
            if endpoint == "_settings":
                self.send_json(200, settings_response(indices))
                return
            if endpoint == "_stats":
                self.send_json(200, stats_response(indices))
                return
            if endpoint == "_field_caps":
                self.send_json(200, field_caps_response(indices))
                return
            if endpoint == "_validate/query":
                self.read_body()
                self.send_json(200, {"valid": True, "_shards": {"total": 1, "successful": 1, "failed": 0}})
                return
            if endpoint == "_analyze":
                self.send_json(200, analyze_response(self.read_body()))
                return
            if endpoint == "_refresh":
                self.send_json(200, {"_shards": {"total": 1, "successful": 1, "failed": 0}})
                return
            raise ApiError(404, "resource_not_found_exception", f"unknown endpoint [{endpoint}]")
        except ApiError as error:
            self.send_error_json(error)
        except Exception as exc:  # 兜底，避免模拟服务因单个请求异常退出
            self.send_error_json(ApiError(500, "internal_server_error", str(exc)))


def main() -> int:
    parser = argparse.ArgumentParser(description="elastic-panel 本地模拟 Elasticsearch 服务")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=9200)
    args = parser.parse_args()
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"Mock Elasticsearch listening on http://{args.host}:{args.port}", flush=True)
    print(f"Indices: {', '.join(INDICES.keys())}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("Stopping mock server", flush=True)
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
