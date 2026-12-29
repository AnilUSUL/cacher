FROM quay.io/keycloak/keycloak:26.8.1
COPY --chown=keycloak:keycloak idp-import/ /opt/keycloak/realm-seed/
COPY --chown=keycloak:keycloak idp-entrypoint.sh /opt/keycloak/idp-entrypoint.sh
ENTRYPOINT ["/bin/bash", "/opt/keycloak/idp-entrypoint.sh"]
