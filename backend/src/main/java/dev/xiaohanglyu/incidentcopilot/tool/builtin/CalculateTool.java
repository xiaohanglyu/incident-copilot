package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

/** Evaluates arithmetic, so the model does not have to. */
@Component
class CalculateTool implements CopilotTool<CalculateTool.Input, BigDecimal> {

    record Input(
            @JsonPropertyDescription("For example (1200 - 950) / 1200 * 100.")
            @NotNull @Size(max = 500)
            @Pattern(groups = ToolChecks.Syntax.class, regexp = "^[0-9.()+\\-*/ ]*[0-9][0-9.()+\\-*/ ]*$")
            String expression) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("calculate",
            "Evaluates an arithmetic expression of decimal numbers, parentheses, and the operators + - * / and "
                    + "returns the numeric result.",
            CopilotToolDefinition.GENERAL);

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public BigDecimal execute(ToolContext context, Input input) {
        try {
            return new Arithmetic(input.expression()).evaluate();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw ToolErrors.invalid();
        }
    }
}
