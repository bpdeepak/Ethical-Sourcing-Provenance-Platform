/** The API sends eligibility reasons as bare codes, so any material in the copy comes from the form. */
export function reasonText(code: string, materials: string[] = []): string {
  switch (code) {
    case "SUPPLIER_NOT_APPROVED":
      return "Your supplier account is not approved yet";
    case "SUPPLIER_BANNED":
      return "Your supplier account is banned";
    case "NO_VALID_CERTIFICATE_FOR_MATERIAL":
      if (materials.length === 0) return "No valid certificate for this material";
      if (materials.length === 1) return `No valid certificate for ${materials[0]}`;
      return `No valid certificate for one of ${materials.join(", ")}`;
    case "SITE_NOT_OWNED":
      return "The chosen site does not belong to your supplier account";
    case "UNKNOWN_SUPPLIER":
      return "A supplier in this record is not known to the platform";
    case "UNKNOWN_RECIPIENT":
      return "The receiving supplier is not known to the platform";
    case "NOT_ELIGIBLE":
      return "The compliance check did not accept this record";
    default:
      return code;
  }
}
