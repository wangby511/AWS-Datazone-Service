package com.example.utils;

import com.example.constant.Constants;
import java.security.SecureRandom;

public class IdUtils {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CHAR_POOL = Constants.ID_CHAR_POOL;

    public static String generateDomainId() {
        StringBuilder sb = new StringBuilder("dzd");
        sb.append(RANDOM.nextBoolean() ? '-' : '_');
        for (int i = 0; i < Constants.DOMAIN_ID_PAYLOAD_LENGTH; i++) {
            sb.append(CHAR_POOL.charAt(RANDOM.nextInt(CHAR_POOL.length())));
        }
        return sb.toString();
    }

    public static String generateProjectId() {
        return generateRandomId(Constants.PROJECT_ID_LENGTH);
    }

    public static String generateDomainUnitId() {
        return generateRandomId(Constants.DOMAIN_UNIT_ID_LENGTH);
    }

    public static String generateEnvironmentProfileId() {
        return generateRandomId(Constants.ENVIRONMENT_PROFILE_ID_LENGTH);
    }

    public static String generateEnvironmentId() {
        return generateRandomId(Constants.ENVIRONMENT_ID_LENGTH);
    }

    public static String generateAssetId() {
        return generateRandomId(Constants.ASSET_ID_LENGTH);
    }

    public static String generateListingId() {
        return generateRandomId(Constants.LISTING_ID_LENGTH);
    }

    public static String generateDataSourceId() {
        return generateRandomId(Constants.DATA_SOURCE_ID_LENGTH);
    }

    public static String generateDataSourceRunId() {
        return generateRandomId(Constants.DATA_SOURCE_RUN_ID_LENGTH);
    }

    public static String generateSubscriptionTargetId() {
        return generateRandomId(Constants.SUBSCRIPTION_TARGET_ID_LENGTH);
    }

    public static String generateSubscriptionRequestId() {
        return generateRandomId(Constants.SUBSCRIPTION_REQUEST_ID_LENGTH);
    }

    public static String generateSubscriptionId() {
        return generateRandomId(Constants.SUBSCRIPTION_ID_LENGTH);
    }

    public static String generateSubscriptionGrantId() {
        return generateRandomId(Constants.SUBSCRIPTION_GRANT_ID_LENGTH);
    }

    public static String generateUserProfileId() {
        return generateRandomId(Constants.USER_PROFILE_ID_LENGTH);
    }

    public static String generateGlossaryId() {
        return generateRandomId(Constants.GLOSSARY_ID_LENGTH);
    }

    public static String generateGlossaryTermId() {
        return generateRandomId(Constants.GLOSSARY_TERM_ID_LENGTH);
    }

    public static String generateDataProductId() {
        return generateRandomId(Constants.DATA_PRODUCT_ID_LENGTH);
    }

    public static String generateAssetFilterId() {
        return generateRandomId(Constants.ASSET_FILTER_ID_LENGTH);
    }

    public static String generateNotificationId() {
        return generateRandomId(Constants.NOTIFICATION_ID_LENGTH);
    }

    public static String buildTypeKey(String domainId, String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return null;
        }
        return domainId + "#" + typeName.trim();
    }

    public static String buildUserKey(String domainId, String userIdentifier) {
        if (userIdentifier == null || userIdentifier.isBlank()) {
            return null;
        }
        return domainId + "#" + userIdentifier.trim();
    }

    public static String buildMemberKey(String userId, String groupId) {
        if (userId != null && !userId.isBlank()) {
            return "USER#" + userId.trim();
        }
        if (groupId != null && !groupId.isBlank()) {
            return "GROUP#" + groupId.trim();
        }
        return null;
    }

    public static String buildAssetRevisionKey(String revision) {
        return Constants.ASSET_REVISION_PREFIX + revision;
    }

    public static String buildExternalIdKey(String domainId, String externalIdentifier) {
        if (externalIdentifier == null || externalIdentifier.isBlank()) {
            return null;
        }
        return domainId + "#" + externalIdentifier;
    }

    private static String generateRandomId(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CHAR_POOL.charAt(RANDOM.nextInt(CHAR_POOL.length())));
        }
        return sb.toString();
    }

    public static String buildDomainArn(String domainId) {
        String region = envOrDefault("AWS_REGION", Constants.DEFAULT_AWS_REGION);
        String accountId = envOrDefault("AWS_ACCOUNT_ID", Constants.DEFAULT_AWS_ACCOUNT_ID);
        return String.format("arn:aws:datazone:%s:%s:domain/%s", region, accountId, domainId);
    }

    public static String buildPortalUrl(String domainId) {
        String region = envOrDefault("AWS_REGION", Constants.DEFAULT_AWS_REGION);
        return String.format("https://%s.datazone.%s.on.aws", domainId, region);
    }

    public static String resolveDefaultAccountId() {
        return envOrDefault("AWS_ACCOUNT_ID", Constants.DEFAULT_AWS_ACCOUNT_ID);
    }

    public static String resolveDefaultRegion() {
        return envOrDefault("AWS_REGION", Constants.DEFAULT_AWS_REGION);
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value != null && !value.isBlank()) ? value : fallback;
    }
}
