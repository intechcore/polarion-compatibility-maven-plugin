package com.intechcore.polarion.compatibility;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HiveMindExportCheckerTest {

    private static final String WORKFLOW_FUNCTION = """
            <module id="com.example.pdf_exporter" version="1.0.0">
                <contribution configuration-id="com.polarion.alm.tracker.workflow.functions">
                    <function name="PDF Export" clazz="com.example.pdf_exporter.PdfExportFunction"/>
                </contribution>
            </module>
            """;

    private static List<Violation> check(String symbolicName, String exportPackage, String descriptor) throws IOException {
        byte[] manifest = TestArchives.manifest(List.of("Bundle-SymbolicName: " + symbolicName, "Export-Package: " + exportPackage));
        return HiveMindExportChecker.check(manifest, descriptor.getBytes(StandardCharsets.UTF_8), "bundle.jar");
    }

    @Test
    void check_shouldReportAWorkflowFunctionInAnExportedPackage() throws IOException {
        // pdf-exporter: the symbolic name has a hyphen, the package an underscore
        assertThat(check("com.example.pdf-exporter;singleton:=true", "com.example.pdf_exporter,com.example.pdf_exporter.rest.model", WORKFLOW_FUNCTION))
                .singleElement()
                .satisfies(violation -> {
                    assertThat(violation.kind()).isEqualTo(Violation.Kind.HIVEMIND_EXPORT);
                    assertThat(violation.subject()).isEqualTo("com.example.pdf_exporter");
                    assertThat(violation.source()).isEqualTo("META-INF/hivemodule.xml");
                    assertThat(violation.detail()).isEqualTo("com.example.pdf_exporter.PdfExportFunction");
                });
    }

    @Test
    void check_shouldReportAnInstanceValueInAnExportedPackage() throws IOException {
        // excel-importer: a velocity tool contributed as an instance: value
        String descriptor = """
                <module id="com.example.excel_importer" version="1.0.0">
                    <contribution configuration-id="com.polarion.alm.richpages.velocityContext">
                        <item key="excelTool" value="instance:com.example.excel_importer.ExcelTool"/>
                    </contribution>
                </module>
                """;

        assertThat(check("com.example.excel-importer", "com.example.excel_importer", descriptor))
                .extracting(Violation::detail)
                .containsExactly("com.example.excel_importer.ExcelTool");
    }

    @Test
    void check_shouldAcceptAPackageWhichIsNotExported() throws IOException {
        assertThat(check("com.example.pdf-exporter", "com.example.pdf_exporter.rest.model", WORKFLOW_FUNCTION)).isEmpty();
    }

    @Test
    void check_shouldAcceptAPackageUnderTheSymbolicName() throws IOException {
        // mailworkflow: Polarion finds the bundle by the package prefix and never scans
        String descriptor = """
                <module id="com.example.mailworkflow" version="1.0.0">
                    <contribution configuration-id="com.polarion.alm.tracker.workflow.functions">
                        <function name="mail" clazz="com.example.mailworkflow.MailWorkflow"/>
                        <function name="other" clazz="com.example.mailworkflow.functions.Other"/>
                    </contribution>
                </module>
                """;

        assertThat(check("com.example.mailworkflow", "com.example.mailworkflow,com.example.mailworkflow.functions", descriptor)).isEmpty();
    }

    @Test
    void check_shouldIgnoreAClassConstructedByAServicePoint() throws IOException {
        // interceptor-manager: HiveMind loads a service implementation with the loader of its own module
        String descriptor = """
                <module id="com.example.interceptor_manager" version="1.0.0">
                    <service-point id="factory" interface="org.apache.hivemind.ServiceInterceptorFactory">
                        <invoke-factory>
                            <construct class="com.example.interceptor_manager.DataServiceInterceptorFactory"/>
                        </invoke-factory>
                    </service-point>
                </module>
                """;

        assertThat(check("com.example.interceptor-manager", "com.example.interceptor_manager", descriptor)).isEmpty();
    }

    @Test
    void check_shouldAcceptABundleWithoutExports() throws IOException {
        byte[] manifest = TestArchives.manifest(List.of("Bundle-SymbolicName: com.example.pdf-exporter"));

        assertThat(HiveMindExportChecker.check(manifest, WORKFLOW_FUNCTION.getBytes(StandardCharsets.UTF_8), "bundle.jar")).isEmpty();
    }

    @Test
    void check_shouldAcceptAJarWithoutSymbolicName() throws IOException {
        byte[] manifest = TestArchives.manifest(List.of("Export-Package: com.example.pdf_exporter"));

        assertThat(HiveMindExportChecker.check(manifest, WORKFLOW_FUNCTION.getBytes(StandardCharsets.UTF_8), "bundle.jar")).isEmpty();
    }

    @Test
    void exportedPackages_shouldReadEveryPackageOfAClauseAndSkipAttributes() {
        assertThat(HiveMindExportChecker.exportedPackages("a.b;version=\"[1,2)\", c.d;e.f;uses:=\"x.y,z\",g"))
                .containsExactly("a.b", "c.d", "e.f", "g");
    }

    @Test
    void exportedPackages_shouldKeepAnEscapedQuoteInsideAQuotedValue() {
        assertThat(HiveMindExportChecker.exportedPackages("a.b;note=\"say \\\"x,y\\\" here\",c.d"))
                .containsExactly("a.b", "c.d");
    }

    @Test
    void exportedPackages_shouldBeEmptyWithoutHeader() {
        assertThat(HiveMindExportChecker.exportedPackages(null)).isEmpty();
    }

    @Test
    void contributedClasses_shouldReadOnlyTheContributions() throws IOException {
        String descriptor = """
                <module id="com.example.tool" version="1.0.0">
                    <service-point id="tool" interface="com.example.tool.api.Tool"/>
                    <contribution configuration-id="first"><item value="instance:com.example.tool.First"/></contribution>
                    <contribution configuration-id="second">
                        <function clazz="com.example.tool.Second$Inner"/>
                    </contribution>
                </module>
                """;

        assertThat(HiveMindExportChecker.contributedClasses(descriptor.getBytes(StandardCharsets.UTF_8)))
                .containsExactly("com.example.tool.First", "com.example.tool.Second$Inner");
    }

    @Test
    void contributedClasses_shouldIgnoreACommentedOutContribution() throws IOException {
        String descriptor = """
                <module id="com.example.tool" version="1.0.0">
                    <!-- <contribution configuration-id="old"><function clazz="com.example.tool.Old"/></contribution> -->
                    <contribution configuration-id="new"><function clazz="com.example.tool.New"/></contribution>
                </module>
                """;

        assertThat(HiveMindExportChecker.contributedClasses(descriptor.getBytes(StandardCharsets.UTF_8)))
                .containsExactly("com.example.tool.New");
    }

    @Test
    void contributedClasses_shouldStopAnEmptyContributionAtItsOwnTag() throws IOException {
        String descriptor = """
                <module id="com.example.tool" version="1.0.0">
                    <contribution configuration-id="empty"/>
                    <service-point id="tool" interface="com.example.tool.api.Tool">
                        <invoke-factory><construct class="com.example.tool.ToolImpl"/></invoke-factory>
                    </service-point>
                </module>
                """;

        assertThat(HiveMindExportChecker.contributedClasses(descriptor.getBytes(StandardCharsets.UTF_8))).isEmpty();
    }

    @Test
    void contributedClasses_shouldIgnoreTheConfigurationPointAndTextWhichIsNotAClassName() throws IOException {
        String descriptor = """
                <module id="com.example.tool" version="1.0.0">
                    <contribution configuration-id="com.example.tool.points.Functions">
                        <function name="see com.example.tool.Hidden" clazz="com.example.tool.Shown"/>
                    </contribution>
                </module>
                """;

        assertThat(HiveMindExportChecker.contributedClasses(descriptor.getBytes(StandardCharsets.UTF_8)))
                .containsExactly("com.example.tool.Shown");
    }

    @Test
    void check_shouldRejectADescriptorWhichIsNotXml() {
        byte[] manifest = TestArchives.manifest(List.of("Bundle-SymbolicName: com.example.pdf-exporter", "Export-Package: com.example.pdf_exporter"));

        assertThatThrownBy(() -> HiveMindExportChecker.check(manifest, "<module><contribution>".getBytes(StandardCharsets.UTF_8), "bundle.jar"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("META-INF/hivemodule.xml");
    }

    @Test
    void check_shouldRejectADoctype() {
        byte[] manifest = TestArchives.manifest(List.of("Bundle-SymbolicName: com.example.pdf-exporter", "Export-Package: com.example.pdf_exporter"));
        byte[] descriptor = "<!DOCTYPE module [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><module>&x;</module>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> HiveMindExportChecker.check(manifest, descriptor, "bundle.jar")).isInstanceOf(IOException.class);
    }
}
