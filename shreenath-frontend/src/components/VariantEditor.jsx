export const totalStock = rows => rows.reduce((sum, [, stock]) => sum + Number(stock), 0);

export function variantMap(rows) {
  const labels = rows.map(([label]) => label.trim().toLowerCase());
  if (labels.includes("") || new Set(labels).size !== rows.length) return null;
  return Object.fromEntries(rows.map(([label, stock]) => [label.trim(), Number(stock)]));
}

export default function VariantEditor({ rows, onChange }) {
  const update = (index, row) => onChange(rows.map((old, i) => i === index ? row : old));
  return (
    <fieldset className="form-group full col-12">
      <legend>Color / size inventory (optional)</legend>
      {rows.map(([label, stock], index) => (
        <div key={index} className="d-flex gap-2 mb-2">
          <input required maxLength={100} aria-label="Color / size" placeholder="Red / M"
            value={label} onChange={e => update(index, [e.target.value, stock])} />
          <input required type="number" min="0" step="1" aria-label="Variant quantity"
            value={stock} onChange={e => update(index, [label, e.target.value])} />
          <button type="button" onClick={() => onChange(rows.filter((_, i) => i !== index))}>Remove</button>
        </div>
      ))}
      <button type="button" onClick={() => onChange([...rows, ["", 0]])}>Add variant</button>
    </fieldset>
  );
}
