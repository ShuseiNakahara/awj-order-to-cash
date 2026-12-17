package com.awj.o2c.common;

/** Realm roles (see infra/keycloak/awj-realm.json and docs/04-security.md). */
public final class Roles {
    public static final String ADMIN = "o2c.admin";
    public static final String SALES_REP = "sales.rep";
    public static final String SALES_MANAGER = "sales.manager";
    public static final String CREDIT = "credit.controller";
    public static final String WAREHOUSE = "warehouse.operator";
    public static final String BILLING = "billing.clerk";
    public static final String AR = "ar.clerk";
    public static final String FINANCE = "finance.controller";
    public static final String AUDITOR = "auditor";

    private Roles() {}
}
