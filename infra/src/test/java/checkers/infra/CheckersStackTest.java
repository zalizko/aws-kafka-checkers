package checkers.infra;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awscdk.App;
import software.amazon.awscdk.AppProps;
import software.amazon.awscdk.Environment;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.assertions.Match;
import software.amazon.awscdk.assertions.Template;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckersStackTest {

    private static Template template;

    @BeforeAll
    static void synthesize(@TempDir Path dir) throws Exception {
        Path dist = Files.createDirectories(dir.resolve("dist"));
        Files.writeString(dist.resolve("index.html"), "<!doctype html>");
        App app = new App(AppProps.builder().outdir(dir.resolve("cdk.out").toString()).build());
        CheckersStack stack = new CheckersStack(app, "Test", StackProps.builder()
                .env(Environment.builder().region(InfraApp.REGION).build()).build(),
                new CheckersStack.Settings("ami-0123456789abcdef0", "Owner/checkers", "alerts@example.com", dist.toString()));
        template = Template.fromStack(stack);
    }

    @Test
    void networkHasNoNatGatewayAndOnlyPublicSubnets() {
        template.resourceCountIs("AWS::EC2::NatGateway", 0);
        template.resourceCountIs("AWS::EC2::Subnet", 2);
        template.allResourcesProperties("AWS::EC2::Subnet", Map.of("MapPublicIpOnLaunch", true));
    }

    @Test
    void serverIsReachableOnlyFromCloudFront() {
        template.resourceCountIs("AWS::EC2::SecurityGroupIngress", 1);
        template.hasResourceProperties("AWS::EC2::SecurityGroupIngress", Map.of(
                "SourcePrefixListId", CheckersStack.CLOUDFRONT_ORIGIN_FACING,
                "FromPort", 80, "ToPort", 80, "IpProtocol", "tcp"));
        template.hasResourceProperties("AWS::EC2::SecurityGroup", Match.not(Match.objectLike(
                Map.of("SecurityGroupIngress", Match.anyValue()))));
        template.hasResourceProperties("AWS::EC2::Instance", Map.of(
                "InstanceType", "t4g.small",
                "ImageId", "ami-0123456789abcdef0"));
        template.resourceCountIs("AWS::EC2::EIP", 1);
    }

    @Test
    void cloudFrontSendsWebSocketAndApiToTheServerAndTheRestToS3() {
        template.hasResourceProperties("AWS::CloudFront::Distribution", Map.of(
                "DistributionConfig", Match.objectLike(Map.of(
                        "DefaultRootObject", "index.html",
                        "CacheBehaviors", List.of(
                                Match.objectLike(Map.of("PathPattern", "/api/*", "ViewerProtocolPolicy", "https-only")),
                                Match.objectLike(Map.of("PathPattern", "/ws", "ViewerProtocolPolicy", "https-only")))))));
        template.resourceCountIs("AWS::CloudFront::OriginAccessControl", 1);
    }

    @Test
    void serverReadsOnlyCheckersParametersAndWritesLogs() {
        template.hasResourceProperties("AWS::Logs::LogGroup", Map.of(
                "LogGroupName", CheckersStack.LOG_GROUP, "RetentionInDays", 7));
        template.hasResourceProperties("AWS::SSM::Parameter", Map.of(
                "Name", "/checkers/images/registry", "Value", "ghcr.io/owner"));
        String policies = template.findResources("AWS::IAM::Policy").toString();
        assertTrue(policies.contains("parameter/checkers/*"), policies);
    }

    @Test
    void onlyMainOfTheRepositoryMayAssumeTheDeployRole() {
        template.resourceCountIs("AWS::IAM::OIDCProvider", 1);
        template.hasResourceProperties("AWS::IAM::Role", Map.of(
                "AssumeRolePolicyDocument", Match.objectLike(Map.of("Statement", List.of(Match.objectLike(Map.of(
                        "Action", "sts:AssumeRoleWithWebIdentity",
                        "Condition", Map.of("StringEquals", Map.of(
                                "token.actions.githubusercontent.com:aud", "sts.amazonaws.com",
                                "token.actions.githubusercontent.com:sub", "repo:Owner/checkers:ref:refs/heads/main")))))))));
    }

    @Test
    void rejectsARepositoryWithoutOwner() {
        assertThrows(IllegalArgumentException.class,
                () -> new CheckersStack.Settings("ami-0123456789abcdef0", "checkers", "alerts@example.com", "dist"));
    }

    @Test
    void schemaRegistriesExistAndTheServerMayUseOnlyTheProductionOne() {
        template.hasResourceProperties("AWS::Glue::Registry", Map.of("Name", "checkers"));
        template.hasResourceProperties("AWS::Glue::Registry", Map.of("Name", "checkers-dev"));
        String policies = template.findResources("AWS::IAM::Policy").toString();
        assertTrue(policies.contains("glue:RegisterSchemaVersion") && policies.contains("schema/checkers/*"), policies);
        assertTrue(!policies.contains("checkers-dev"), policies);
    }

    @Test
    void consumerLagAlarmsMailTheAlertAddress() {
        template.resourceCountIs("AWS::CloudWatch::Alarm", 2);
        template.hasResourceProperties("AWS::CloudWatch::Alarm", Map.of(
                "Namespace", "Checkers", "MetricName", "ConsumerLag", "Statistic", "Maximum", "Threshold", 100,
                "EvaluationPeriods", 5, "TreatMissingData", "notBreaching"));
        template.hasResourceProperties("AWS::SNS::Subscription", Map.of(
                "Protocol", "email", "Endpoint", "alerts@example.com"));
        String policies = template.findResources("AWS::IAM::Policy").toString();
        assertTrue(policies.contains("cloudwatch:PutMetricData") && policies.contains("cloudwatch:namespace=Checkers"),
                policies);
    }

    @Test
    void budgetAlertsAtFiveAndTwentyDollars() {
        String budget = template.findResources("Custom::AWS").toString();
        assertTrue(budget.contains("CreateBudget") && budget.contains("DeleteBudget"), budget);
        assertTrue(budget.contains("\"Threshold\":5") && budget.contains("\"Threshold\":20"), budget);
        assertTrue(budget.contains("alerts@example.com"), budget);
    }
}
