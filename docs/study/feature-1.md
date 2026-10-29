# Feature 1 — Employers and payroll-deduction repayment

## Code walkthrough

1. **Flyway V2** creates `employers` and `payroll_runs`, seeds the system user, copies distinct `employees.employer_name` into `employers`, back-fills `employer_id`, drops `employer_name`, and replaces the unique key with `(employer_id, employee_code)`.
2. **Employer CRUD** (`EmployerService` / `AdminEmployerController`) manages name, `payrollDay` (1–28), and active flag with DTO records.
3. **Employee create** now requires `employerId`; responses include both id and name from the LAZY `Employer` association (loaded inside `@Transactional`).
4. **`POST /api/admin/payroll-runs/{employerId}`** → `PayrollService.run`:
   - If `(employer_id, month)` exists → return stored summary with `replay=true` (idempotent).
   - Else load DISBURSED advances for that employer only, set REPAID, write history with `SystemActor`, insert `payroll_runs`.
5. **Scheduler** (`PayrollScheduler`) is off unless `payroll.scheduler.enabled=true`; then it runs the same service for employers whose `payroll_day` is today (UTC).
6. **Report** JPQL groups by `employer.id` / `employer.name` instead of the removed string column.

## Interview questions

**Q1: Why migrate `employer_name` to a table instead of keeping a string?**  
Normalization: one place for payroll day and active flag; employees share a stable FK; renames do not scatter across rows.

**Q2: How is a payroll run idempotent?**  
Unique `(employer_id, month)`. First run inserts the summary; a second call finds the row and returns it without settling again.

**Q3: Why a system actor for history?**  
Automated transitions still need `changed_by_user_id` (FK NOT NULL). A dedicated non-login user records that payroll—not a human admin—made the change.

**Q4: Why disable the scheduler by default?**  
Local/dev and tests must not mutate data on a wall-clock cron. Enable explicitly in environments that own the schedule.

**Q5: What does “only that employer’s employees” protect?**  
A payroll batch must not repay advances belonging to another company; the query filters by `employee.employer.id`.

## Break-it experiments

1. Call payroll twice for the same month — second response must have `replay=true` and identical counts; no extra history rows.
2. Create DISBURSED advances under two employers; run payroll for A — only A’s advances become REPAID.
3. Set `payroll.scheduler.enabled=true` with a `payroll_day` matching today and watch logs call `runForPayrollDay` (use a throwaway DB).
