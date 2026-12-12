{{- define "service.fullname" -}}
{{- required "fullnameOverride must be set (it is the service's logical hostname)" .Values.fullnameOverride -}}
{{- end -}}

{{- define "service.labels" -}}
app.kubernetes.io/name: {{ include "service.fullname" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/part-of: esp
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{- define "service.selectorLabels" -}}
app.kubernetes.io/name: {{ include "service.fullname" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}

{{/* Turns env-file text (KEY=VALUE lines, # comments, blanks) into quoted YAML map entries. Also used by the umbrella chart. */}}
{{- define "service.envData" -}}
{{- range $line := splitList "\n" (. | default "") }}
{{- $line = trim $line }}
{{- if and $line (not (hasPrefix "#" $line)) }}
{{- $kv := regexSplit "=" $line 2 }}
{{- if ne (len $kv) 2 }}{{ fail (printf "invalid env line (want KEY=VALUE): %q" $line) }}{{ end }}
{{ index $kv 0 }}: {{ index $kv 1 | quote }}
{{- end }}
{{- end }}
{{- end -}}
