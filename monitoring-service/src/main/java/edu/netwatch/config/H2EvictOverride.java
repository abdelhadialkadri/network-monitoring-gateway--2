package edu.netwatch.config;

import com.zaxxer.hikari.SQLExceptionOverride;
import java.sql.SQLException;

public class H2EvictOverride implements SQLExceptionOverride {
    @java.lang.Override
    public Override adjudicate(SQLException e) {
        int code = e.getErrorCode();
        return code == 90121 || code == 90067 || code == 90098
                ? Override.MUST_EVICT //قلعنا الاتصال
                : Override.CONTINUE_EVICT;//كمل شغلك
    }
}
