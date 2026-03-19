# =============================================================================
# SFTP Pipeline Module  -  Outputs
# =============================================================================

output "transfer_server_endpoint" {
  description = "Transfer Family SFTP server endpoint hostname  -  external systems connect here (e.g. s-xxxx.server.transfer.ap-southeast-1.amazonaws.com)"
  value       = aws_transfer_server.sftp.endpoint
}

output "transfer_server_id" {
  description = "Transfer Family server ID"
  value       = aws_transfer_server.sftp.id
}

output "transfer_user_name" {
  description = "SFTP username for external system connections"
  value       = aws_transfer_user.bank_upload.user_name
}
