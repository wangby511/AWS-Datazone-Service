package com.example.constant;

public class Constants {
    public static final String GSI_BY_DOMAIN = "by-domain";
    public static final String GSI_BY_PROJECT = "by-project";
    public static final String GSI_BY_PROFILE = "by-profile";
    public static final String GSI_BY_ENVIRONMENT = "by-environment";
    public static final String GSI_BY_EXTERNAL_ID = "by-external-id";
    public static final String GSI_BY_LISTING_ID = "by-listing-id";
    public static final String GSI_BY_DATA_SOURCE = "by-data-source";
    public static final String GSI_BY_APPROVER_PROJECT = "by-approver-project";
    public static final String GSI_BY_REQUESTER_PROJECT = "by-requester-project";
    public static final String GSI_BY_OWNING_PROJECT = "by-owning-project";
    public static final String GSI_BY_LISTING = "by-listing";
    public static final String GSI_BY_SUBSCRIPTION = "by-subscription";
    public static final String GSI_BY_TARGET = "by-target";
    public static final String GSI_BY_DOMAIN_UNIT = "by-domain-unit";
    public static final String GSI_BY_USER_KEY = "by-user-key";
    public static final String GSI_BY_MEMBER = "by-member";
    public static final String GSI_BY_PARENT = "by-parent";
    public static final String GSI_BY_GLOSSARY = "by-glossary";
    public static final String GSI_BY_ASSET = "by-asset";

    public static final String CALLER_USER_HEADER = "x-datazone-user-id";
    public static final String AUTH_MODE_ENV = "AUTH_MODE";
    public static final String AUTH_MODE_HYBRID = "HYBRID";
    public static final String AUTH_MODE_SIGV4_STRICT = "SIGV4_STRICT";
    public static final String REQUEST_ID_HEADER = "x-amzn-RequestId";
    public static final String ERROR_TYPE_HEADER = "x-amzn-ErrorType";
    public static final String DEFAULT_SYSTEM_CALLER = "SYSTEM";
    public static final int MAX_DOMAIN_UNIT_DEPTH = 5;
    public static final int CLIENT_TOKEN_MAX_LENGTH = 128;
    public static final String CLIENT_TOKEN_REGEX = "^[\\x21-\\x7E]{1,128}$";
    public static final long IDEMPOTENCY_TTL_SECONDS = 86_400L;
    public static final String MANAGED_TYPE_PREFIX = "amazon.datazone.";

    public static final String IAM_ROLE_ARN_REGEX = "^arn:aws[^:]*:iam::\\d{12}:(role|role/service-role)/[\\w+=,.@-]*$";
    public static final String STS_ASSUMED_ROLE_ARN_REGEX = "^arn:(aws[a-z-]*):sts::(\\d{12}):assumed-role/([^/]+)/(.+)$";
    public static final String IAM_PRINCIPAL_ARN_REGEX = "^arn:(aws[a-z-]*):iam::(\\d{12}):(user|role|root)(/.*)?$";
    public static final String AWS_ACCOUNT_ID_REGEX = "^\\d{12}$";
    public static final String AWS_REGION_REGEX = "^[a-z]{2}-[a-z]{4,10}-\\d$";
    public static final String ID_CHAR_POOL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";

    public static final String DOMAIN_ID_RULE_REFERENCE = "^dzd[-_][a-zA-Z0-9_-]{1,36}$";
    public static final int DOMAIN_ID_PAYLOAD_LENGTH = 36;
    public static final String PROJECT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int PROJECT_ID_LENGTH = 36;
    public static final int DOMAIN_UNIT_ID_LENGTH = 36;
    public static final String ENVIRONMENT_PROFILE_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int ENVIRONMENT_PROFILE_ID_LENGTH = 36;
    public static final String ENVIRONMENT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int ENVIRONMENT_ID_LENGTH = 36;
    public static final String BLUEPRINT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final String ASSET_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int ASSET_ID_LENGTH = 36;
    public static final String LISTING_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int LISTING_ID_LENGTH = 36;
    public static final String DATA_SOURCE_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int DATA_SOURCE_ID_LENGTH = 36;
    public static final String DATA_SOURCE_RUN_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int DATA_SOURCE_RUN_ID_LENGTH = 36;
    public static final String CONNECTION_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final String SUBSCRIPTION_TARGET_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int SUBSCRIPTION_TARGET_ID_LENGTH = 36;
    public static final String SUBSCRIPTION_REQUEST_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int SUBSCRIPTION_REQUEST_ID_LENGTH = 36;
    public static final String SUBSCRIPTION_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int SUBSCRIPTION_ID_LENGTH = 36;
    public static final String SUBSCRIPTION_GRANT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int SUBSCRIPTION_GRANT_ID_LENGTH = 36;
    public static final String USER_PROFILE_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int USER_PROFILE_ID_LENGTH = 36;
    public static final String DOMAIN_UNIT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final String GLOSSARY_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int GLOSSARY_ID_LENGTH = 36;
    public static final String GLOSSARY_TERM_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int GLOSSARY_TERM_ID_LENGTH = 36;
    public static final String DATA_PRODUCT_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int DATA_PRODUCT_ID_LENGTH = 36;
    public static final String ASSET_FILTER_ID_REGEX = "^[a-zA-Z0-9_-]{1,36}$";
    public static final int ASSET_FILTER_ID_LENGTH = 36;
    public static final String TYPE_NAME_REGEX = "^[a-zA-Z][a-zA-Z0-9._-]{0,127}$";
    public static final String POSITIVE_INTEGER_REGEX = "^[1-9]\\d*$";

    public static final String ASSET_REVISION_LATEST = "LATEST";
    public static final String ASSET_REVISION_PREFIX = "REV#";
    public static final String DEFAULT_TYPE_REVISION = "1";

    public static final int DEFAULT_MAX_RESULTS = 10;
    public static final int MIN_MAX_RESULTS = 1;
    public static final int MAX_MAX_RESULTS = 50;

    public static final String DEFAULT_DOMAIN_VERSION = "V2";
    public static final String DEFAULT_AWS_REGION = "us-east-1";
    public static final String DEFAULT_AWS_ACCOUNT_ID = "123456789012";
    public static final String DEFAULT_ENVIRONMENT_PROVIDER = "Amazon DataZone";
}
