# Stage 4 — Report, requests file, README

## Report SQL in plain MySQL

```sql
-- JOIN + GROUP BY
SELECT e.employer_name,
       COUNT(a.id) AS total_requests,
       COALESCE(SUM(a.amount), 0) AS total_amount,
       SUM(a.status = 'REQUESTED') AS requested_count,
       SUM(a.status = 'APPROVED') AS approved_count,
       SUM(a.status = 'REJECTED') AS rejected_count,
       SUM(a.status = 'DISBURSED') AS disbursed_count,
       SUM(a.status = 'REPAID') AS repaid_count
FROM advance_requests a
JOIN employees e ON e.id = a.employee_id
GROUP BY e.employer_name;

-- HAVING (last 30 days, min request count)
SELECT e.id, e.full_name, e.employer_name, COUNT(a.id) AS request_count
FROM advance_requests a
JOIN employees e ON e.id = a.employee_id
WHERE a.requested_at >= NOW() - INTERVAL 30 DAY
GROUP BY e.id, e.full_name, e.employer_name
HAVING COUNT(a.id) >= 2;
```

## WHERE vs HAVING

`WHERE` filters rows **before** aggregation. `HAVING` filters groups **after** `GROUP BY`. “Employees with at least N requests” needs `HAVING COUNT(*) >= N` because the count does not exist until the group is formed.

## Constructor expression

JPQL `select new com.example...EmployerSummary(...)` tells Hibernate to call that constructor per result row, returning DTOs directly instead of entity graphs.

## JPQL vs native

JPQL is entity/field oriented and portable across dialects. Native SQL is useful for DB-specific functions, but couples you to MySQL syntax. This report uses JPQL constructor expressions with comments naming JOIN / GROUP BY / HAVING.

## Interview questions

**Q1: WHERE vs HAVING?**  
WHERE filters rows before grouping; HAVING filters aggregated groups (e.g. `COUNT(*) >= 2`).

**Q2: What is a JPQL constructor expression?**  
`select new FullyQualifiedDto(...)` so the query returns DTO instances instead of entities.

**Q3: Why comment JOIN/GROUP BY/HAVING above the queries?**  
Makes the SQL concept explicit for readers and interview discussion without digging through generated SQL.
