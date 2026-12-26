package checkers.infra;

import software.amazon.awscdk.ArnComponents;
import software.amazon.awscdk.CfnOutput;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.Fn;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.cloudfront.AllowedMethods;
import software.amazon.awscdk.services.cloudfront.BehaviorOptions;
import software.amazon.awscdk.services.cloudfront.CachePolicy;
import software.amazon.awscdk.services.cloudfront.Distribution;
import software.amazon.awscdk.services.cloudfront.OriginProtocolPolicy;
import software.amazon.awscdk.services.cloudfront.OriginRequestPolicy;
import software.amazon.awscdk.services.cloudfront.PriceClass;
import software.amazon.awscdk.services.cloudfront.ViewerProtocolPolicy;
import software.amazon.awscdk.services.cloudfront.origins.HttpOrigin;
import software.amazon.awscdk.services.cloudfront.origins.S3BucketOrigin;
import software.amazon.awscdk.services.cloudwatch.Alarm;
import software.amazon.awscdk.services.cloudwatch.ComparisonOperator;
import software.amazon.awscdk.services.cloudwatch.Metric;
import software.amazon.awscdk.services.cloudwatch.TreatMissingData;
import software.amazon.awscdk.services.cloudwatch.actions.SnsAction;
import software.amazon.awscdk.services.ec2.BlockDevice;
import software.amazon.awscdk.services.ec2.BlockDeviceVolume;
import software.amazon.awscdk.services.ec2.CfnEIP;
import software.amazon.awscdk.services.ec2.EbsDeviceOptions;
import software.amazon.awscdk.services.ec2.EbsDeviceVolumeType;
import software.amazon.awscdk.services.ec2.Instance;
import software.amazon.awscdk.services.ec2.InstanceClass;
import software.amazon.awscdk.services.ec2.InstanceSize;
import software.amazon.awscdk.services.ec2.InstanceType;
import software.amazon.awscdk.services.ec2.MachineImage;
import software.amazon.awscdk.services.ec2.Peer;
import software.amazon.awscdk.services.ec2.Port;
import software.amazon.awscdk.services.ec2.SecurityGroup;
import software.amazon.awscdk.services.ec2.SubnetConfiguration;
import software.amazon.awscdk.services.ec2.SubnetSelection;
import software.amazon.awscdk.services.ec2.SubnetType;
import software.amazon.awscdk.services.ec2.UserData;
import software.amazon.awscdk.services.ec2.Vpc;
import software.amazon.awscdk.services.glue.CfnRegistry;
import software.amazon.awscdk.services.iam.ManagedPolicy;
import software.amazon.awscdk.services.iam.OidcProviderNative;
import software.amazon.awscdk.services.iam.PolicyStatement;
import software.amazon.awscdk.services.iam.Role;
import software.amazon.awscdk.services.iam.ServicePrincipal;
import software.amazon.awscdk.services.iam.WebIdentityPrincipal;
import software.amazon.awscdk.services.logs.LogGroup;
import software.amazon.awscdk.services.logs.RetentionDays;
import software.amazon.awscdk.services.s3.BlockPublicAccess;
import software.amazon.awscdk.services.sns.Topic;
import software.amazon.awscdk.services.sns.subscriptions.EmailSubscription;
import software.amazon.awscdk.services.s3.Bucket;
import software.amazon.awscdk.services.s3.BucketEncryption;
import software.amazon.awscdk.services.s3.deployment.BucketDeployment;
import software.amazon.awscdk.services.s3.deployment.Source;
import software.amazon.awscdk.services.ssm.StringParameter;
import software.amazon.awscdk.customresources.AwsCustomResource;
import software.amazon.awscdk.customresources.AwsCustomResourcePolicy;
import software.amazon.awscdk.customresources.AwsSdkCall;
import software.amazon.awscdk.customresources.PhysicalResourceId;
import software.constructs.Construct;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public class CheckersStack extends Stack {

    public record Settings(String serverAmi, String githubRepo, String alertEmail, String frontendDist) {

        public Settings {
            if (!githubRepo.matches("[\\w.-]+/[\\w.-]+")) {
                throw new IllegalArgumentException("githubRepo must look like owner/name: " + githubRepo);
            }
        }

        String imageRegistry() {
            return "ghcr.io/" + githubRepo.substring(0, githubRepo.indexOf('/')).toLowerCase(Locale.ROOT);
        }
    }

    static final String CLOUDFRONT_ORIGIN_FACING = "pl-fab65393";
    static final String LOG_GROUP = "/checkers/app";
    static final String PARAMETERS = "/checkers/";
    static final String GITHUB_OIDC = "token.actions.githubusercontent.com";
    static final String BUDGET = "checkers-monthly";
    static final String SCHEMA_REGISTRY = "checkers";
    static final int LAG_ALARM_THRESHOLD = 100;

    public CheckersStack(Construct scope, String id, StackProps props, Settings settings) {
        super(scope, id, props);

        Vpc vpc = Vpc.Builder.create(this, "Vpc")
                .maxAzs(2)
                .natGateways(0)
                .subnetConfiguration(List.of(SubnetConfiguration.builder()
                        .name("public").subnetType(SubnetType.PUBLIC).cidrMask(24).build()))
                .build();

        SecurityGroup serverSecurityGroup = SecurityGroup.Builder.create(this, "ServerSecurityGroup")
                .vpc(vpc)
                .description("HTTP from CloudFront only; no SSH, access goes through SSM Session Manager")
                .build();
        serverSecurityGroup.addIngressRule(Peer.prefixList(CLOUDFRONT_ORIGIN_FACING), Port.tcp(80), "CloudFront");

        LogGroup logs = LogGroup.Builder.create(this, "Logs")
                .logGroupName(LOG_GROUP)
                .retention(RetentionDays.ONE_WEEK)
                .removalPolicy(RemovalPolicy.DESTROY)
                .build();

        Role serverRole = Role.Builder.create(this, "ServerRole")
                .assumedBy(new ServicePrincipal("ec2.amazonaws.com"))
                .managedPolicies(List.of(ManagedPolicy.fromAwsManagedPolicyName("AmazonSSMManagedInstanceCore")))
                .build();
        serverRole.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("ssm:GetParameter", "ssm:GetParameters"))
                .resources(List.of(formatArn(ArnComponents.builder()
                        .service("ssm").resource("parameter").resourceName("checkers/*").build())))
                .build());
        logs.grantWrite(serverRole);
        schemaRegistries(serverRole);
        consumerLagAlarms(serverRole, settings.alertEmail());

        Instance server = Instance.Builder.create(this, "Server")
                .vpc(vpc)
                .vpcSubnets(SubnetSelection.builder().subnetType(SubnetType.PUBLIC).build())
                .instanceType(InstanceType.of(InstanceClass.T4G, InstanceSize.SMALL))
                .machineImage(MachineImage.genericLinux(Map.of(InfraApp.REGION, settings.serverAmi())))
                .securityGroup(serverSecurityGroup)
                .role(serverRole)
                .requireImdsv2(true)
                .userData(serverUserData())
                .blockDevices(List.of(BlockDevice.builder()
                        .deviceName("/dev/xvda")
                        .volume(BlockDeviceVolume.ebs(8, EbsDeviceOptions.builder()
                                .volumeType(EbsDeviceVolumeType.GP3).encrypted(true).build()))
                        .build()))
                .build();

        CfnEIP address = CfnEIP.Builder.create(this, "ServerAddress")
                .domain("vpc")
                .instanceId(server.getInstanceId())
                .build();
        String serverDnsName = "ec2-" + Fn.join("-", Fn.split(".", address.getAttrPublicIp()))
                + "." + getRegion() + ".compute.amazonaws.com";

        Bucket site = Bucket.Builder.create(this, "Site")
                .blockPublicAccess(BlockPublicAccess.BLOCK_ALL)
                .encryption(BucketEncryption.S3_MANAGED)
                .enforceSsl(true)
                .removalPolicy(RemovalPolicy.DESTROY)
                .autoDeleteObjects(true)
                .build();

        BehaviorOptions toServer = BehaviorOptions.builder()
                .origin(HttpOrigin.Builder.create(serverDnsName)
                        .protocolPolicy(OriginProtocolPolicy.HTTP_ONLY)
                        .httpPort(80)
                        .build())
                .viewerProtocolPolicy(ViewerProtocolPolicy.HTTPS_ONLY)
                .allowedMethods(AllowedMethods.ALLOW_ALL)
                .cachePolicy(CachePolicy.CACHING_DISABLED)
                .originRequestPolicy(OriginRequestPolicy.ALL_VIEWER)
                .build();

        Distribution distribution = Distribution.Builder.create(this, "Cdn")
                .comment("Checkers on Kafka")
                .priceClass(PriceClass.PRICE_CLASS_100)
                .defaultRootObject("index.html")
                .defaultBehavior(BehaviorOptions.builder()
                        .origin(S3BucketOrigin.withOriginAccessControl(site))
                        .viewerProtocolPolicy(ViewerProtocolPolicy.REDIRECT_TO_HTTPS)
                        .cachePolicy(CachePolicy.CACHING_OPTIMIZED)
                        .build())
                .additionalBehaviors(new TreeMap<>(Map.of("/api/*", toServer, "/ws", toServer)))
                .build();

        BucketDeployment.Builder.create(this, "SiteFiles")
                .sources(List.of(Source.asset(settings.frontendDist())))
                .destinationBucket(site)
                .distribution(distribution)
                .distributionPaths(List.of("/*"))
                .memoryLimit(256)
                .build();

        StringParameter.Builder.create(this, "AllowedOriginsParameter")
                .parameterName(PARAMETERS + "web/allowed-origins")
                .stringValue("https://" + distribution.getDistributionDomainName())
                .build();
        StringParameter.Builder.create(this, "ImageRegistryParameter")
                .parameterName(PARAMETERS + "images/registry")
                .stringValue(settings.imageRegistry())
                .build();

        budget(settings.alertEmail());

        Role deployRole = githubDeployRole(settings.githubRepo(), server);

        CfnOutput.Builder.create(this, "Url").value("https://" + distribution.getDistributionDomainName()).build();
        CfnOutput.Builder.create(this, "ServerInstanceId").value(server.getInstanceId()).build();
        CfnOutput.Builder.create(this, "SiteBucket").value(site.getBucketName()).build();
        CfnOutput.Builder.create(this, "DistributionId").value(distribution.getDistributionId()).build();
        CfnOutput.Builder.create(this, "DeployRoleArn").value(deployRole.getRoleArn()).build();
    }

    private Role githubDeployRole(String githubRepo, Instance server) {
        OidcProviderNative github = OidcProviderNative.Builder.create(this, "GithubOidc")
                .url("https://" + GITHUB_OIDC)
                .clientIds(List.of("sts.amazonaws.com"))
                .build();
        Role role = Role.Builder.create(this, "GithubDeployRole")
                .description("GitHub Actions deploys from " + githubRepo + " (main)")
                .maxSessionDuration(Duration.hours(1))
                .assumedBy(new WebIdentityPrincipal(github.getOidcProviderArn(), Map.of("StringEquals", Map.of(
                        GITHUB_OIDC + ":aud", "sts.amazonaws.com",
                        GITHUB_OIDC + ":sub", "repo:" + githubRepo + ":ref:refs/heads/main"))))
                .build();
        role.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("sts:AssumeRole"))
                .resources(List.of("arn:aws:iam::" + getAccount() + ":role/cdk-*"))
                .build());
        role.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("ssm:SendCommand"))
                .resources(List.of(
                        formatArn(ArnComponents.builder().service("ec2").resource("instance")
                                .resourceName(server.getInstanceId()).build()),
                        formatArn(ArnComponents.builder().service("ssm").account("").resource("document")
                                .resourceName("AWS-RunShellScript").build())))
                .build());
        role.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("ssm:GetCommandInvocation", "ssm:ListCommandInvocations"))
                .resources(List.of("*"))
                .build());
        role.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("cloudformation:DescribeStacks"))
                .resources(List.of(getStackId()))
                .build());
        return role;
    }

    private static UserData serverUserData() {
        UserData userData = UserData.forLinux();
        userData.addCommands(
                "set -euxo pipefail",
                "dnf install -y docker",
                "systemctl enable --now docker",
                "mkdir -p /opt/checkers",
                "cat > /opt/checkers/deploy.sh <<'DEPLOY'\n" + resource("server/deploy.sh") + "DEPLOY",
                "chmod 755 /opt/checkers/deploy.sh",
                "/opt/checkers/deploy.sh || echo 'First deploy skipped: images or SSM parameters are not there yet'");
        return userData;
    }

    private void schemaRegistries(Role serverRole) {
        CfnRegistry production = CfnRegistry.Builder.create(this, "SchemaRegistry")
                .name(SCHEMA_REGISTRY)
                .description("Avro schemas of the checkers Kafka topics")
                .build();
        CfnRegistry.Builder.create(this, "DevSchemaRegistry")
                .name(SCHEMA_REGISTRY + "-dev")
                .description("Avro schemas of the checkers Kafka topics, local development")
                .build();
        String prefix = "arn:aws:glue:" + getRegion() + ":" + getAccount() + ":";
        serverRole.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("glue:GetRegistry", "glue:CreateSchema", "glue:GetSchema", "glue:UpdateSchema",
                        "glue:RegisterSchemaVersion", "glue:GetSchemaByDefinition", "glue:ListSchemaVersions",
                        "glue:PutSchemaVersionMetadata", "glue:QuerySchemaVersionMetadata"))
                .resources(List.of(production.getAttrArn(), prefix + "schema/" + SCHEMA_REGISTRY + "/*"))
                .build());
        serverRole.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("glue:GetSchemaVersion"))
                .resources(List.of("*"))
                .build());
    }

    private void consumerLagAlarms(Role serverRole, String email) {
        serverRole.addToPolicy(PolicyStatement.Builder.create()
                .actions(List.of("cloudwatch:PutMetricData"))
                .resources(List.of("*"))
                .conditions(Map.of("StringEquals", Map.of("cloudwatch:namespace", "Checkers")))
                .build());
        Topic alerts = Topic.Builder.create(this, "Alerts").topicName("checkers-alerts").build();
        alerts.addSubscription(new EmailSubscription(email));
        for (String service : List.of("game-service", "gateway")) {
            Metric lag = Metric.Builder.create()
                    .namespace("Checkers")
                    .metricName("ConsumerLag")
                    .dimensionsMap(Map.of("Service", service))
                    .statistic("Maximum")
                    .period(Duration.minutes(1))
                    .build();
            Alarm alarm = Alarm.Builder.create(this, "ConsumerLagAlarm-" + service)
                    .alarmName("checkers-" + service + "-consumer-lag")
                    .alarmDescription(service + " is more than " + LAG_ALARM_THRESHOLD + " records behind")
                    .metric(lag)
                    .threshold(LAG_ALARM_THRESHOLD)
                    .comparisonOperator(ComparisonOperator.GREATER_THAN_THRESHOLD)
                    .evaluationPeriods(5)
                    .treatMissingData(TreatMissingData.NOT_BREACHING)
                    .build();
            alarm.addAlarmAction(new SnsAction(alerts));
            alarm.addOkAction(new SnsAction(alerts));
        }
    }

    private void budget(String email) {
        AwsCustomResource.Builder.create(this, "Budget")
                .onCreate(AwsSdkCall.builder()
                        .service("Budgets")
                        .action("CreateBudget")
                        .region("us-east-1")
                        .parameters(Map.of(
                                "AccountId", getAccount(),
                                "Budget", Map.of(
                                        "BudgetName", BUDGET,
                                        "BudgetType", "COST",
                                        "TimeUnit", "MONTHLY",
                                        "BudgetLimit", Map.of("Amount", "20", "Unit", "USD")),
                                "NotificationsWithSubscribers", List.of(alert(5, email), alert(20, email))))
                        .physicalResourceId(PhysicalResourceId.of(BUDGET))
                        .build())
                .onDelete(AwsSdkCall.builder()
                        .service("Budgets")
                        .action("DeleteBudget")
                        .region("us-east-1")
                        .parameters(Map.of("AccountId", getAccount(), "BudgetName", BUDGET))
                        .ignoreErrorCodesMatching("NotFoundException")
                        .build())
                .policy(AwsCustomResourcePolicy.fromStatements(List.of(PolicyStatement.Builder.create()
                        .actions(List.of("budgets:ModifyBudget", "budgets:ViewBudget"))
                        .resources(List.of("arn:aws:budgets::" + getAccount() + ":budget/" + BUDGET))
                        .build())))
                .installLatestAwsSdk(false)
                .build();
    }

    private static Map<String, Object> alert(int usd, String email) {
        return Map.of(
                "Notification", Map.of(
                        "NotificationType", "ACTUAL",
                        "ComparisonOperator", "GREATER_THAN",
                        "Threshold", usd,
                        "ThresholdType", "ABSOLUTE_VALUE"),
                "Subscribers", List.of(Map.of("SubscriptionType", "EMAIL", "Address", email)));
    }

    private static String resource(String name) {
        try (InputStream in = CheckersStack.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
