package com.eureka.session.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String tableName        = "Eureka";         // main data table: sessions, knowledge, tasks, projects
    private String apiKeysTableName = "EurekaApiKeys";  // API keys for B2C + B2B users (replaces EurekaB2C)
    private String usageTableName   = "EurekaUsage";    // usage tracking for billing
    private String awsRegion = "us-east-1";
    private int    maxSizeKb   = 400;
    private int    bufferSizeKb = 390;
    private String dynamodbEndpointUrl;
    private String jwtSecret = "";

    // OpenSearch config — local dev defaults; set OPENSEARCH_AWS_REGION to switch to AWS SigV4
    private String  opensearchHost      = "localhost";
    private int     opensearchPort      = 9200;
    private boolean opensearchUseSsl    = false;
    private String  opensearchUsername  = "";
    private String  opensearchPassword  = "";
    private String  opensearchAwsRegion = "";
    private String  opensearchSearchIndex = "eurekasessions";
    private String  opensearchWriteIndex  = "eureka-sessions";

    public String getTableName()                            { return tableName; }
    public void   setTableName(String v)                    { this.tableName = v; }

    public String getApiKeysTableName()                     { return apiKeysTableName; }
    public void   setApiKeysTableName(String v)             { this.apiKeysTableName = v; }

    public String getUsageTableName()                       { return usageTableName; }
    public void   setUsageTableName(String v)               { this.usageTableName = v; }

    public String getAwsRegion()                            { return awsRegion; }
    public void   setAwsRegion(String v)                    { this.awsRegion = v; }

    public int  getMaxSizeKb()                              { return maxSizeKb; }
    public void setMaxSizeKb(int v)                         { this.maxSizeKb = v; }

    public int  getBufferSizeKb()                           { return bufferSizeKb; }
    public void setBufferSizeKb(int v)                      { this.bufferSizeKb = v; }

    public String getDynamodbEndpointUrl()                  { return dynamodbEndpointUrl; }
    public void   setDynamodbEndpointUrl(String v)          { this.dynamodbEndpointUrl = v; }

    public String getJwtSecret()                            { return jwtSecret; }
    public void   setJwtSecret(String v)                    { this.jwtSecret = v; }

    public String  getOpensearchHost()                      { return opensearchHost; }
    public void    setOpensearchHost(String v)              { this.opensearchHost = v; }

    public int     getOpensearchPort()                      { return opensearchPort; }
    public void    setOpensearchPort(int v)                 { this.opensearchPort = v; }

    public boolean isOpensearchUseSsl()                     { return opensearchUseSsl; }
    public void    setOpensearchUseSsl(boolean v)           { this.opensearchUseSsl = v; }

    public String  getOpensearchUsername()                  { return opensearchUsername; }
    public void    setOpensearchUsername(String v)          { this.opensearchUsername = v; }

    public String  getOpensearchPassword()                  { return opensearchPassword; }
    public void    setOpensearchPassword(String v)          { this.opensearchPassword = v; }

    public String  getOpensearchAwsRegion()                 { return opensearchAwsRegion; }
    public void    setOpensearchAwsRegion(String v)         { this.opensearchAwsRegion = v; }

    public String  getOpensearchSearchIndex()               { return opensearchSearchIndex; }
    public void    setOpensearchSearchIndex(String v)       { this.opensearchSearchIndex = v; }

    public String  getOpensearchWriteIndex()                { return opensearchWriteIndex; }
    public void    setOpensearchWriteIndex(String v)        { this.opensearchWriteIndex = v; }
}
