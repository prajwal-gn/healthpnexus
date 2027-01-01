

package in.healthpnexus.verification;

public record DraftFact(
        Long id,
        String document_id,
        String test,
        String value,
        String unit,
        String reference_low,
        String reference_high,
        Integer line_number,
        String source_line,
        String status
) {
}
