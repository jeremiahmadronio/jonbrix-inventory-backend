"""PostgreSQL connection helper for Jonbrix python-forecasting service.

Reads DB_URL (supporting JDBC format like jdbc:postgresql://localhost:5432/db),
DB_USERNAME, and DB_PASSWORD from the parent jonbrix-inventory/.env file.
"""

from __future__ import annotations

import logging
import os
from pathlib import Path
from urllib.parse import urlparse

import psycopg2
from dotenv import load_dotenv

log = logging.getLogger("jonbrix.forecasting.db")

_BASE_DIR = Path(__file__).resolve().parent
_PARENT_ENV = _BASE_DIR.parent / ".env"
_LOCAL_ENV = _BASE_DIR / ".env"

if _PARENT_ENV.exists():
    load_dotenv(_PARENT_ENV)
if _LOCAL_ENV.exists():
    load_dotenv(_LOCAL_ENV, override=True)


def _parse_db_params() -> dict:
    """Parse PostgreSQL connection parameters from environment variables.

    Supports both standard ``postgresql://`` URLs and Spring Boot JDBC URLs
    (``jdbc:postgresql://...``).

    Returns:
        dict: Keyword arguments compatible with ``psycopg2.connect``.

    Raises:
        RuntimeError: If ``DB_URL`` is missing or does not include a database name.
    """
    raw_url = (os.getenv("DB_URL") or "").strip()
    username = (os.getenv("DB_USERNAME") or "").strip()
    password = os.getenv("DB_PASSWORD") or ""

    if not raw_url:
        raise RuntimeError(
            "DB_URL is not configured. Ensure jonbrix-inventory/.env defines DB_URL, DB_USERNAME, and DB_PASSWORD."
        )

    cleaned_url = raw_url[5:] if raw_url.startswith("jdbc:") else raw_url
    parsed = urlparse(cleaned_url)

    dbname = (parsed.path or "").lstrip("/")
    if not dbname:
        raise RuntimeError(f"Could not extract database name from DB_URL: {raw_url}")

    return {
        "host": parsed.hostname or "localhost",
        "port": parsed.port or 5432,
        "dbname": dbname,
        "user": username or parsed.username or "postgres",
        "password": password or parsed.password or "",
    }


def get_connection():
    """Open a new PostgreSQL connection using the parsed environment config.

    Returns:
        psycopg2.extensions.connection: Active database connection.
    """
    params = _parse_db_params()
    return psycopg2.connect(**params)


def verify_database_connection() -> None:
    """Execute a lightweight ``SELECT 1`` probe to verify database reachability.

    Raises:
        Exception: Propagates connection or query errors from psycopg2.
    """
    conn = get_connection()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT 1")
            cur.fetchone()
        log.info("Connected to PostgreSQL database successfully.")
    finally:
        conn.close()
