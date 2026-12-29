package edu.netwatch.config;

import com.zaxxer.hikari.SQLExceptionOverride;
import java.sql.SQLException;

/** Drops pooled H2 connections that still point at a dead AUTO_SERVER host. */
public class H2EvictOverride implements SQLExceptionOverride {
    @java.lang.Override // qualified: SQLExceptionOverride.Override shadows the annotation
    public Override adjudicate(SQLException e) {
        int code = e.getErrorCode();
        return code == 90121 || code == 90067 || code == 90098
                ? Override.MUST_EVICT
                : Override.CONTINUE_EVICT;
    }
}
