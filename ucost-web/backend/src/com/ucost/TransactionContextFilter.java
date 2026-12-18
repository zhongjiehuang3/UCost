package com.ucost;

import jakarta.servlet.*;
import jakarta.servlet.annotation.WebFilter;
import java.io.IOException;

@WebFilter("/api/*")
public final class TransactionContextFilter implements Filter {
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        ReplicatedTransaction.clear();
        try {
            chain.doFilter(request, response);
        } finally {
            ReplicatedTransaction.clear();
        }
    }
}
