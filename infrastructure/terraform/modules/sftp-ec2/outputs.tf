output "instance_id" {
  description = "EC2 instance ID"
  value       = aws_instance.sftp.id
}

output "public_ip" {
  description = "Elastic IP attached to the SFTP instance (set sftp_host to this in tfvars)"
  value       = aws_eip.sftp.public_ip
}

output "public_dns" {
  description = "Public DNS name for the SFTP instance"
  value       = aws_eip.sftp.public_dns
}

output "security_group_id" {
  description = "Security group ID for the SFTP EC2 instance"
  value       = aws_security_group.sftp_server.id
}
