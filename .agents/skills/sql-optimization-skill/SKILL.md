---
name: sql-optimization-skill
description: >-
  Provides guidelines, techniques, and workflows for profiling, refactoring, and optimizing database queries and schema designs.
  Use when analyzing slow database queries, writing EXPLAIN plans, creating indexes, optimizing joins, refactoring subqueries, or handling database performance bottlenecks.
---

# SQL Optimization Skill

This skill equips the agent with systematic techniques to profile, diagnose, and optimize relational database (PostgreSQL, MySQL, SQLite, SQL Server) queries and schema indexing structures.

---

## 🚀 5-Step Query Optimization Workflow

```mermaid
graph TD
  A["1. Identify Slow Query & Logs"] --> B["2. Run EXPLAIN ANALYZE"]
  B --> C["3. Diagnose Bottlenecks (Seq Scans, Spills)"]
  C --> D["4. Apply Indexes / Refactor Query"]
  D --> E["5. Verify Execution Plan & Execution Time"]
```

---

## 🔍 Step 1: Execution Plan Analysis (`EXPLAIN ANALYZE`)

Always inspect the actual execution plan before modifying SQL or adding indexes:

```sql
EXPLAIN (ANALYZE, BUFFERS, COSTS, VERBOSE)
SELECT u.id, u.email, COUNT(o.id) AS total_orders
FROM users u
JOIN orders o ON u.id = o.user_id
WHERE u.created_at >= '2026-01-01'
GROUP BY u.id, u.email;
```

### Key Red Flags in Execution Plans:
1. **Sequential Scans (Seq Scan)** on large tables where an index scan was expected.
2. **High Filter Removal Ratio**: E.g., `Rows Removed by Filter: 950000` out of 1,000,000.
3. **Nested Loop Joins on Unindexed Keys**: O(N * M) performance impact.
4. **Sort / Hash Spill to Disk**: Insufficient `work_mem` causing temp files on disk.

---

## ⚡ Step 2: Indexing Strategies & Patterns

### 1. SARGable Conditions (Search Argument Able)
Ensure `WHERE` clauses allow index usage:
- ❌ **Non-SARGable**: `WHERE YEAR(created_at) = 2026` (prevents index scan)
- ✅ **SARGable**: `WHERE created_at >= '2026-01-01' AND created_at < '2027-01-01'`

### 2. Composite Indexes (ESR Rule)
Structure composite index columns in order of:
1. **E**quality (`=` conditions)
2. **S**ort (`ORDER BY` columns)
3. **R**ange (`>`, `<`, `BETWEEN`, `LIKE 'abc%'`)

Example:
```sql
-- Query:
SELECT * FROM orders WHERE status = 'COMPLETED' AND total_amount > 100 ORDER BY created_at DESC;

-- Optimal Index:
CREATE INDEX idx_orders_status_created_amount ON orders (status, created_at DESC, total_amount);
```

### 3. Covering Indexes
Include fetched fields in the index payload to allow **Index Only Scans**:
```sql
CREATE INDEX idx_users_email_name ON users (email) INCLUDE (full_name);
```

---

## 🛠 Step 3: Query Refactoring Best Practices

### 1. Keyset Pagination (Seek Method) over `OFFSET`
- ❌ **Slow Offset**: `SELECT * FROM posts ORDER BY id LIMIT 20 OFFSET 100000;` (Reads & discards 100,000 rows)
- ✅ **Seek Method**: `SELECT * FROM posts WHERE id < 900000 ORDER BY id DESC LIMIT 20;`

### 2. CTEs vs Subqueries vs JOINs
- Avoid `IN (SELECT ...)` subqueries for large sets; use `EXISTS` or `INNER JOIN`.
- In PostgreSQL 12+, use `WITH cte AS MATERIALIZED (...)` or `NOT MATERIALIZED` intentionally based on whether optimization boundary isolation is desired.

### 3. Select Only Necessary Columns
- Avoid `SELECT *`. Retrieve explicitly required columns to reduce I/O and payload serialization overhead.

---

## 📊 Step 4: Verification & Benchmarking

Re-run `EXPLAIN ANALYZE` post-optimization and verify:
- **Execution Time**: Significant decrease in total execution time (ms).
- **Shared Hit Rate**: `Buffers: shared hit=...` showing high memory cache usage vs disk reads.
- **Index Usage**: Query uses newly added index (`Index Scan` or `Index Only Scan`).
