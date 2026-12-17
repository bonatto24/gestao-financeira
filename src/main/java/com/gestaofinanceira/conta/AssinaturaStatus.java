package com.gestaofinanceira.conta;

public enum AssinaturaStatus {
    NONE, ACTIVE, PAST_DUE, SUSPENDED, CANCELED;

    /** Traduz o status de uma assinatura (preapproval) do Mercado Pago: pending, authorized, paused, cancelled. */
    public static AssinaturaStatus doMercadoPago(String mp, AssinaturaStatus atual) {
        if (mp == null) {
            return atual;
        }
        return switch (mp.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "authorized" -> ACTIVE;
            case "paused" -> SUSPENDED;
            case "cancelled", "canceled" -> CANCELED;
            default -> atual;   // pending e desconhecidos não mudam nada
        };
    }
}
