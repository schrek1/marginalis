"""Order status labels for the shop's order list."""

from datetime import datetime, timedelta

PAYMENT_WINDOW = timedelta(minutes=15)


def is_expired(created_at: datetime, now: datetime) -> bool:
    return now - created_at > PAYMENT_WINDOW


def label(order: dict, now: datetime) -> str:
    if order.get("paid_at"):
        return "paid"
    if order.get("cancelled_at"):
        return "cancelled"
    if is_expired(order["created_at"], now):
        return "expired"
    return "pending"


def labels(orders: list[dict], now: datetime) -> dict[str, str]:
    return {order["id"]: label(order, now) for order in orders}


def count_by_label(orders: list[dict], now: datetime) -> dict[str, int]:
    counts: dict[str, int] = {}
    for status in labels(orders, now).values():
        counts[status] = counts.get(status, 0) + 1
    return counts
