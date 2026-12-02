package dev.movingcastle.castlelib.portal.compat.kubejs;

@FunctionalInterface
public interface PortalResolver {
    void resolve(PortalResolveContext context);
}
