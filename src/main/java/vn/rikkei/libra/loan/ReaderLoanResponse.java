package vn.rikkei.libra.loan;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Một lượt mượn trong danh sách tra cứu của bạn đọc. */
public record ReaderLoanResponse(Long id, Long bookId, String bookTitle, LocalDate borrowedAt,
                                 LocalDate dueDate, LocalDate returnedAt, Integer renewCount,
                                 String status, long overdueDays, long lateFee) {

    /** Phí trễ hạn mỗi ngày, tính bằng đồng. */
    public static final long LATE_FEE_PER_DAY = 5_000;

    /** Gọi trong transaction: book là LAZY. */
    public static ReaderLoanResponse from(Loan l, LocalDate today) {
        String status;
        long overdueDays = 0;
        if (l.getReturnedAt() != null) {
            status = "RETURNED";
            if (l.getReturnedAt().isAfter(l.getDueDate())) {
                overdueDays = ChronoUnit.DAYS.between(l.getDueDate(), l.getReturnedAt());
            }
        } else if (l.getDueDate().isBefore(today)) {
            status = "OVERDUE";
            overdueDays = ChronoUnit.DAYS.between(l.getDueDate(), today);
        } else {
            status = "ACTIVE";
        }
        return new ReaderLoanResponse(l.getId(), l.getBook().getId(), l.getBook().getTitle(),
                l.getBorrowedAt(), l.getDueDate(), l.getReturnedAt(), l.getRenewCount(),
                status, overdueDays, overdueDays * LATE_FEE_PER_DAY);
    }
}
